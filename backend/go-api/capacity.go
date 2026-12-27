package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net/http"
	"sync"
	"time"

	"github.com/gin-gonic/gin"
	"github.com/redis/go-redis/v9"
)

// Only cache misses consume slots. Slow upstreams have independent budgets.
var (
	errBusy           = errors.New("service busy")
	elecSlots         = make(chan struct{}, 8)
	elecWaiters       = make(chan struct{}, 32)
	washerBatches     = make(chan struct{}, 2)
	questionSlots     = make(chan struct{}, 4)
	contributionSlots = make(chan struct{}, 2)
	importSlots       = make(chan struct{}, 1)
)

func acquire(slots chan struct{}) bool {
	select {
	case slots <- struct{}{}:
		return true
	default:
		return false
	}
}

// Absorb a short burst without building an unbounded queue behind a slow origin.
func acquireElectricity(ctx context.Context) bool {
	if acquire(elecSlots) {
		return true
	}
	if !acquire(elecWaiters) {
		return false
	}
	defer func() { <-elecWaiters }()
	timer := time.NewTimer(750 * time.Millisecond)
	defer timer.Stop()
	select {
	case elecSlots <- struct{}{}:
		return true
	case <-ctx.Done():
		return false
	case <-timer.C:
		return false
	}
}

func busy(c *gin.Context) {
	c.Header("Retry-After", "3")
	c.JSON(http.StatusServiceUnavailable, gin.H{"ok": false, "error": "查询较多，请稍后再试"})
}

func guardRequests(c *gin.Context) {
	start := time.Now()
	defer func() {
		traffic.record(c.FullPath(), c.Writer.Status(), time.Since(start), time.Now())
		if (c.Writer.Status() >= 500 && c.Writer.Status() != 503) || time.Since(start) > time.Second {
			log.Printf("api %s %s status=%d duration_ms=%d", c.Request.Method, c.FullPath(), c.Writer.Status(), time.Since(start).Milliseconds())
		}
	}()
	c.Header("Cache-Control", "no-store")
	if c.Request.Method == http.MethodPost {
		var limit int64 = 64 << 10
		switch c.FullPath() {
		case "/api/v1/rag/ingest":
			limit = 4 << 20
		case "/api/v1/rag/ingest-file":
			limit = 9 << 20 // 8 MiB file + multipart framing
		}
		if c.Request.ContentLength > limit {
			c.AbortWithStatusJSON(413, gin.H{"ok": false, "error": "请求过大，请拆分提交"})
			return
		}
		c.Request.Body = http.MaxBytesReader(c.Writer, c.Request.Body, limit)
		// Reject oversized chunked JSON before a decoder can accept a truncated prefix.
		if limit == 64<<10 {
			body, err := io.ReadAll(c.Request.Body)
			if err != nil {
				c.AbortWithStatusJSON(413, gin.H{"ok": false, "error": "请求过大或不完整"})
				return
			}
			c.Request.Body = io.NopCloser(bytes.NewReader(body))
		}
	}
	c.Next()
}

// One small snapshot per process, including short negative caching on failures.
type snapshot struct {
	mu    sync.Mutex
	until time.Time
	data  []byte
	ready bool
}

func (p *snapshot) read(ttl time.Duration, load func() []byte) []byte {
	data, _ := p.readReady(ttl, func() ([]byte, bool) { b := load(); return b, b != nil })
	return data
}

// Python accepts requests before the database is ready. Avoid keeping a partial
// response for the full TTL, but still coalesce hits during an outage.
func (p *snapshot) readReady(ttl time.Duration, load func() ([]byte, bool)) ([]byte, bool) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if time.Now().After(p.until) {
		p.data, p.ready = load()
		if !p.ready {
			ttl = time.Second
		}
		p.until = time.Now().Add(ttl)
	}
	return p.data, p.ready
}

func (s *AppServer) bankStats() []byte {
	body, _ := s.bank.readReady(30*time.Second, func() ([]byte, bool) {
		ctx, cancel := context.WithTimeout(context.Background(), 1500*time.Millisecond)
		defer cancel()
		req, err := http.NewRequestWithContext(ctx, "GET", s.pyWorker+"/internal/rag/stats", nil)
		if err != nil {
			return nil, false
		}
		resp, err := s.httpClient.Do(req)
		if err != nil {
			return nil, false
		}
		defer resp.Body.Close()
		if resp.StatusCode != 200 {
			return nil, false
		}
		data, err := io.ReadAll(io.LimitReader(resp.Body, 512<<10))
		var status struct {
			OK bool `json:"ok"`
		}
		if err != nil || json.Unmarshal(data, &status) != nil {
			return nil, false
		}
		return data, status.OK
	})
	return body
}

// Never trigger mirror probes or per-device queries from the public landing page.
func (s *AppServer) handleOverview(c *gin.Context) {
	body, ready := s.overview.readReady(time.Minute, func() ([]byte, bool) {
		ctx, cancel := context.WithTimeout(context.Background(), time.Second)
		defer cancel()
		p := s.rdb.Pipeline()
		mirrors := p.Get(ctx, mirrorCacheKey)
		charger := p.Get(ctx, chargerCacheKey)
		total := p.Get(ctx, dlTotalKey)
		daily := p.Get(ctx, dlDailyPrefix+time.Now().Format("2006-01-02"))
		uv := p.PFCount(ctx, dlUvTotalKey)
		_, _ = p.Exec(ctx)
		out := gin.H{"ok": true}
		var sources []MirrorSource
		if json.Unmarshal([]byte(mirrors.Val()), &sources) != nil || len(sources) == 0 {
			sources = defaultMirrors(s.apkVersion)
		}
		out["sources"] = sources
		if (total.Err() == nil || total.Err() == redis.Nil) && (daily.Err() == nil || daily.Err() == redis.Nil) && uv.Err() == nil {
			out["downloads"] = gin.H{"total_downloads": parseRedisInt64(total.Val()), "today_downloads": parseRedisInt64(daily.Val()), "total_unique_users": uv.Val()}
		}
		var snap ChargerRelayResponse
		if json.Unmarshal([]byte(charger.Val()), &snap) == nil && snap.OK {
			out["charger"] = gin.H{"summary": snap.Summary, "liveMode": snap.LiveMode, "updatedAt": snap.UpdatedAt}
		}
		var bank struct {
			OK    bool  `json:"ok"`
			Total int64 `json:"total_questions"`
		}
		if json.Unmarshal(s.bankStats(), &bank) == nil && bank.OK {
			out["bank"] = gin.H{"total_questions": bank.Total}
		}
		data, _ := json.Marshal(out)
		return data, out["bank"] != nil && out["downloads"] != nil
	})
	if ready {
		c.Header("Cache-Control", "public, max-age=30")
	}
	c.Data(200, "application/json; charset=utf-8", body)
}
