package main

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"os/signal"
	"sort"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/gin-gonic/gin"
	"github.com/redis/go-redis/v9"
	"golang.org/x/sync/singleflight"
)

type MirrorSource struct {
	ID        string `json:"id"`
	Name      string `json:"name"`
	Tag       string `json:"tag"`
	URL       string `json:"url"`
	Note      string `json:"note"`
	LatencyMs int64  `json:"latency_ms"`
	Healthy   bool   `json:"healthy"`
	CheckedAt string `json:"checked_at"`
}

type MirrorResponse struct {
	Version   string         `json:"version"`
	FromCache bool           `json:"from_cache"`
	Sources   []MirrorSource `json:"sources"`
}

type CleanExplainReq struct {
	Question string `json:"question" binding:"required"`
	UseAI    bool   `json:"use_ai"`
}

type PyCleanExplainResp struct {
	CleanedText string   `json:"cleaned_text"`
	RemovedTags int      `json:"removed_tags"`
	Keywords    []string `json:"keywords"`
	Explanation string   `json:"explanation"`
	Engine      string   `json:"engine"`
	ProcessedMs int64    `json:"processed_ms"`
}

type AppServer struct {
	overview, bank, calendar snapshot
	rdb                      *redis.Client
	sf                       singleflight.Group
	pyWorker                 string
	httpClient               *http.Client
	apkVersion               string
}

const (
	mirrorCacheKey = "mju:mirrors:v1"
	mirrorCacheTTL = 5 * time.Minute
)

func getEnv(k, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(k)); v != "" {
		return v
	}
	return fallback
}

func defaultMirrors(ver string) []MirrorSource {
	apkName := fmt.Sprintf("MjuCampus-%s-release.apk", ver)
	rawGitHub := fmt.Sprintf("https://github.com/Yun1uo-07/Mju-tool/releases/download/%s/%s", ver, apkName)
	list := make([]MirrorSource, 0, 6)
	if qiniuURL := getEnv("QINIU_APK_URL", ""); qiniuURL != "" {
		list = append(list, MirrorSource{
			ID:   "qiniu",
			Name: "七牛云官方 CDN 极速线路",
			Tag:  "国内满速首选",
			URL:  qiniuURL,
			Note: "备案域名对象存储直连，免代理三网秒下",
		})
	}
	list = append(list,
		MirrorSource{ID: "ghfast", Name: "国内高速线路 1（ghfast）", Tag: "自动择优", URL: "https://ghfast.top/" + rawGitHub, Note: "三网直连推荐"},
		MirrorSource{ID: "ghproxy", Name: "国内高速线路 2（gh-proxy）", Tag: "电信/移动优", URL: "https://gh-proxy.com/" + rawGitHub, Note: "线路 1 繁忙时自动接管"},
		MirrorSource{ID: "llkk", Name: "国内高速线路 3（llkk）", Tag: "教育网优", URL: "https://gh.llkk.cc/" + rawGitHub, Note: "高校网络低延迟"},
		MirrorSource{ID: "ghp-ci", Name: "国内高速线路 4（ghproxy.net）", Tag: "华东节点", URL: "https://ghproxy.net/" + rawGitHub, Note: "备用加速通道"},
		MirrorSource{ID: "github-rel", Name: "GitHub Releases 官方页", Tag: "源码与历史版", URL: "https://github.com/Yun1uo-07/Mju-tool/releases/latest", Note: "查看完整更新日志与校验值"},
	)
	return list
}

func (s *AppServer) probeOneMirror(ctx context.Context, src MirrorSource) MirrorSource {
	start := time.Now()
	reqCtx, cancel := context.WithTimeout(ctx, 4*time.Second)
	defer cancel()

	// Use Range: bytes=0-1023 to verify real APK reachability with minimal bandwidth!
	req, err := http.NewRequestWithContext(reqCtx, http.MethodGet, src.URL, nil)
	if err != nil {
		src.Healthy = false
		src.LatencyMs = 9999
		src.CheckedAt = time.Now().Format(time.RFC3339)
		return src
	}
	req.Header.Set("Range", "bytes=0-1023")
	req.Header.Set("User-Agent", "MjuCampus-HealthProbe/1.0")

	resp, err := s.httpClient.Do(req)
	elapsed := time.Since(start).Milliseconds()
	src.CheckedAt = time.Now().Format(time.RFC3339)
	if err != nil {
		src.Healthy = false
		src.LatencyMs = 9999
		return src
	}
	defer resp.Body.Close()
	_, _ = io.CopyN(io.Discard, resp.Body, 1024)

	if resp.StatusCode == http.StatusOK || resp.StatusCode == http.StatusPartialContent {
		src.Healthy = true
		src.LatencyMs = elapsed
	} else {
		src.Healthy = false
		src.LatencyMs = 9999
	}
	return src
}

func (s *AppServer) refreshMirrors(ctx context.Context) ([]MirrorSource, error) {
	list := defaultMirrors(s.apkVersion)
	results := make([]MirrorSource, len(list))
	var wg sync.WaitGroup

	for i, m := range list {
		wg.Add(1)
		go func(idx int, item MirrorSource) {
			defer wg.Done()
			results[idx] = s.probeOneMirror(ctx, item)
		}(i, m)
	}
	wg.Wait()

	sort.SliceStable(results, func(i, j int) bool {
		if results[i].ID == "qiniu" && results[i].Healthy {
			return true
		}
		if results[j].ID == "qiniu" && results[j].Healthy {
			return false
		}
		if results[i].ID == "github-rel" {
			return false
		}
		if results[j].ID == "github-rel" {
			return true
		}
		if results[i].Healthy != results[j].Healthy {
			return results[i].Healthy
		}
		return results[i].LatencyMs < results[j].LatencyMs
	})

	if raw, err := json.Marshal(results); err == nil {
		_ = s.rdb.Set(ctx, mirrorCacheKey, raw, mirrorCacheTTL).Err()
	}
	return results, nil
}

// GET /api/v1/health — probes Go + Redis + downstream Python FastAPI worker
func (s *AppServer) handleHealth(c *gin.Context) {
	ctx, cancel := context.WithTimeout(c.Request.Context(), 3*time.Second)
	defer cancel()

	redisOK := true
	redisStart := time.Now()
	if err := s.rdb.Ping(ctx).Err(); err != nil {
		redisOK = false
	}
	redisMs := time.Since(redisStart).Milliseconds()

	pyOK := false
	pyStart := time.Now()
	req, _ := http.NewRequestWithContext(ctx, http.MethodGet, s.pyWorker+"/internal/health", nil)
	if resp, err := s.httpClient.Do(req); err == nil {
		pyOK = resp.StatusCode == http.StatusOK
		_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 8<<10))
		resp.Body.Close()
	}
	pyMs := time.Since(pyStart).Milliseconds()

	c.JSON(http.StatusOK, gin.H{
		"service": "mju-go-api",
		"status":  "ok",
		"time":    time.Now().Format(time.RFC3339),
		"dependencies": gin.H{
			"redis":     gin.H{"ok": redisOK, "latency_ms": redisMs},
			"py_worker": gin.H{"ok": pyOK, "latency_ms": pyMs},
		},
	})
}

// GET /api/v1/mirrors — Redis cached + singleflight deduplicated concurrent probe
func (s *AppServer) handleMirrors(c *gin.Context) {
	ctx := c.Request.Context()
	force := c.Query("refresh") == "1"

	if !force || s.rdb.TTL(ctx, mirrorCacheKey).Val() > mirrorCacheTTL-time.Minute {
		if cached, err := s.rdb.Get(ctx, mirrorCacheKey).Bytes(); err == nil && len(cached) > 0 {
			var sources []MirrorSource
			if json.Unmarshal(cached, &sources) == nil {
				c.JSON(http.StatusOK, MirrorResponse{
					Version:   s.apkVersion,
					FromCache: true,
					Sources:   sources,
				})
				return
			}
		}
	}

	val, err, _ := s.sf.Do("probe-mirrors", func() (any, error) {
		return s.refreshMirrors(context.Background())
	})
	if err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"error": "probe failed"})
		return
	}
	c.JSON(http.StatusOK, MirrorResponse{
		Version:   s.apkVersion,
		FromCache: false,
		Sources:   val.([]MirrorSource),
	})
}

// GET /api/v1/remote-config — lightweight client governance & dynamic switches
func (s *AppServer) handleRemoteConfig(c *gin.Context) {
	c.JSON(http.StatusOK, gin.H{
		"latest_version": s.apkVersion,
		"min_supported":  "v0.20.0",
		"features": gin.H{
			"ai_wrong_book": true,
			"charger_live":  true,
			"campus_3d_map": true,
			"pickup_5in1":   true,
		},
		"notice": "",
	})
}

// POST /api/v1/ai/clean-explain — IP rate limit + SHA-256 question cache -> internal Python FastAPI
func (s *AppServer) handleCleanExplain(c *gin.Context) {
	ctx := c.Request.Context()
	var reqBody CleanExplainReq
	if err := c.ShouldBindJSON(&reqBody); err != nil {
		c.JSON(http.StatusBadRequest, gin.H{"error": "question is required"})
		return
	}
	trimmed := strings.TrimSpace(reqBody.Question)
	if len(trimmed) > 4000 {
		c.JSON(http.StatusBadRequest, gin.H{"error": "question too long (max 4000 chars)"})
		return
	}

	// 1. Redis Fixed-Window Rate Limit (20 req/min per IP)
	clientIP := c.ClientIP()
	rlKey := fmt.Sprintf("mju:rl:ai:%s:%d", clientIP, time.Now().Unix()/60)
	count, err := s.rdb.Incr(ctx, rlKey).Result()
	if err == nil {
		if count == 1 {
			_ = s.rdb.Expire(ctx, rlKey, 65*time.Second).Err()
		}
		if count > 20 {
			c.JSON(http.StatusTooManyRequests, gin.H{"error": "rate limit exceeded, please retry in 1 minute"})
			return
		}
	}

	// 2. Question SHA-256 Hash Deduplication Cache (zero duplicate Python/LLM compute!)
	sum := sha256.Sum256([]byte(fmt.Sprintf("%v|%s", reqBody.UseAI, trimmed)))
	cacheKey := "mju:ai:q:" + hex.EncodeToString(sum[:16])

	if cached, err := s.rdb.Get(ctx, cacheKey).Bytes(); err == nil && len(cached) > 0 {
		var pyResp PyCleanExplainResp
		if json.Unmarshal(cached, &pyResp) == nil {
			c.JSON(http.StatusOK, gin.H{
				"cache_hit": true,
				"data":      pyResp,
			})
			return
		}
	}

	// 3. Singleflight + Internal HTTP call to Python FastAPI worker
	res, err, _ := s.sf.Do(cacheKey, func() (any, error) {
		if !acquire(questionSlots) {
			return nil, errBusy
		}
		defer func() { <-questionSlots }()
		payload, _ := json.Marshal(reqBody)
		callCtx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
		defer cancel()

		httpReq, err := http.NewRequestWithContext(callCtx, http.MethodPost, s.pyWorker+"/internal/clean-explain", bytes.NewReader(payload))
		if err != nil {
			return nil, err
		}
		httpReq.Header.Set("Content-Type", "application/json")

		resp, err := s.httpClient.Do(httpReq)
		if err != nil {
			return nil, err
		}
		defer resp.Body.Close()

		body, err := io.ReadAll(io.LimitReader(resp.Body, 512<<10))
		if err != nil {
			return nil, err
		}
		if resp.StatusCode != http.StatusOK {
			return nil, fmt.Errorf("py-worker returned %d: %s", resp.StatusCode, string(body))
		}
		var pyResp PyCleanExplainResp
		if err := json.Unmarshal(body, &pyResp); err != nil {
			return nil, err
		}
		_ = s.rdb.Set(context.Background(), cacheKey, body, 24*time.Hour).Err()
		return pyResp, nil
	})
	if err == errBusy {
		busy(c)
		return
	}
	if err != nil {
		c.JSON(http.StatusBadGateway, gin.H{"error": err.Error()})
		return
	}

	c.JSON(http.StatusOK, gin.H{
		"cache_hit": false,
		"data":      res.(PyCleanExplainResp),
	})
}

func main() {
	redisAddr := getEnv("REDIS_ADDR", "redis:6379")
	pyWorker := strings.TrimRight(getEnv("PY_WORKER_URL", "http://py-worker:8000"), "/")
	apkVer := getEnv("MJU_APK_VERSION", "v0.21.7")
	port := getEnv("PORT", "8080")

	rdb := redis.NewClient(&redis.Options{
		Addr:     redisAddr,
		PoolSize: 12, MaxActiveConns: 16, MinIdleConns: 1,
		PoolTimeout: 600 * time.Millisecond, MaxRetries: -1, ContextTimeoutEnabled: true,
		DialTimeout:  2 * time.Second,
		ReadTimeout:  2 * time.Second,
		WriteTimeout: 2 * time.Second,
	})

	defer rdb.Close()
	transport := http.DefaultTransport.(*http.Transport).Clone()
	transport.MaxIdleConns = 32
	transport.MaxIdleConnsPerHost = 8
	transport.MaxConnsPerHost = 12
	transport.IdleConnTimeout = 45 * time.Second
	srv := &AppServer{
		rdb:        rdb,
		pyWorker:   pyWorker,
		apkVersion: apkVer,
		httpClient: &http.Client{Timeout: 25 * time.Second, Transport: transport},
	}

	daemonCtx, stopDaemons := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stopDaemons()

	// Background periodic mirror health warm-up every 5 minutes
	go func() {
		select {
		case <-daemonCtx.Done():
			return
		case <-time.After(3 * time.Second):
			_, _, _ = srv.sf.Do("probe-mirrors", func() (any, error) { return srv.refreshMirrors(daemonCtx) })
		}
		ticker := time.NewTicker(5 * time.Minute)
		defer ticker.Stop()
		for {
			select {
			case <-daemonCtx.Done():
				return
			case <-ticker.C:
				_, _, _ = srv.sf.Do("probe-mirrors", func() (any, error) { return srv.refreshMirrors(daemonCtx) })
			}
		}
	}()

	// Background periodic 23-pile campus charger live patrol every 2 minutes
	go srv.startChargerDaemon(daemonCtx)

	gin.SetMode(gin.ReleaseMode)
	r := gin.New()
	r.Use(guardRequests, gin.Recovery())

	// App-compatible charger relay & hot-reload token endpoints (works natively with Android ChargerApi.kt!)
	r.GET("/api/status", srv.handleChargerStatus)
	r.POST("/api/admin/token", srv.handleChargerAdminToken)

	v1 := r.Group("/api/v1")
	{
		v1.GET("/health", srv.handleHealth)
		v1.GET("/overview", srv.handleOverview)
		v1.GET("/mirrors", srv.handleMirrors)
		v1.GET("/remote-config", srv.handleRemoteConfig)
		v1.GET("/config/calendar", srv.handleGetCalendar)
		v1.GET("/download/latest", srv.handleDownloadRedirect)
		v1.HEAD("/download/latest", srv.handleDownloadRedirect)
		v1.GET("/download/stats", srv.handleDownloadStats)
		v1.POST("/ai/clean-explain", srv.handleCleanExplain)
		v1.GET("/chargers/status", srv.handleChargerStatus)
		v1.GET("/chargers/token-status", srv.handleChargerTokenStatus)
		v1.GET("/washers/status", srv.handleWasherStatus)
		v1.GET("/elec/query", srv.handleElecQuery)
		v1.POST("/rag/ask", srv.handleRagAsk)
		v1.POST("/rag/contribute", srv.handleRagContribute)
		v1.POST("/rag/ingest", srv.handleRagIngest)
		v1.POST("/rag/ingest-file", srv.handleRagIngestFile)
		v1.GET("/rag/stats", srv.handleRagStats)
		v1.GET("/admin/overview", srv.handleAdminOverview)
		v1.POST("/admin/calendar", srv.handleAdminSetCalendar)
	}

	httpSrv := &http.Server{
		Addr:              ":" + port,
		Handler:           r,
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       60 * time.Second,
		WriteTimeout:      120 * time.Second,
		IdleTimeout:       60 * time.Second,
		MaxHeaderBytes:    32 << 10,
	}
	go func() {
		<-daemonCtx.Done()
		shutCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = httpSrv.Shutdown(shutCtx)
	}()

	log.Printf("mju-go-api listening on :%s (redis=%s, py=%s)", port, redisAddr, pyWorker)
	if err := httpSrv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
		log.Fatal(err)
	}
}
