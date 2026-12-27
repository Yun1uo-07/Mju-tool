package main

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/gin-gonic/gin"
)

const (
	dlTotalKey     = "mju:stats:dl:total"
	dlUvTotalKey   = "mju:stats:dl:uv:total"
	dlDailyPrefix  = "mju:stats:dl:daily:"
	dlUvDayPrefix  = "mju:stats:dl:uv:"
	dlSourcePrefix = "mju:stats:dl:source:"
)

type DailyDownloadPoint struct {
	Date      string `json:"date"`
	Downloads int64  `json:"downloads"`
	Unique    int64  `json:"unique"`
}

func (s *AppServer) resolveMirrorURL(ctx context.Context, mirrorID string) (string, string) {
	// Prefer live cached mirrors (already sorted with Qiniu first when configured)
	var sources []MirrorSource
	if cached, err := s.rdb.Get(ctx, mirrorCacheKey).Bytes(); err == nil && len(cached) > 0 {
		_ = json.Unmarshal(cached, &sources)
	}
	if len(sources) == 0 {
		sources = defaultMirrors(s.apkVersion)
	}

	target := strings.TrimSpace(strings.ToLower(mirrorID))
	if target != "" {
		for _, m := range sources {
			if strings.ToLower(m.ID) == target && m.URL != "" {
				return m.ID, m.URL
			}
		}
	}

	// Pick first healthy mirror (excluding github-rel page unless nothing else exists)
	for _, m := range sources {
		if m.ID != "github-rel" && m.Healthy && m.URL != "" {
			return m.ID, m.URL
		}
	}
	for _, m := range sources {
		if m.ID != "github-rel" && m.URL != "" {
			return m.ID, m.URL
		}
	}
	return sources[0].ID, sources[0].URL
}

// GET /api/v1/download/latest?mirror=qiniu|ghfast&source=web|app|pwa
// Zero-bandwidth-cost 302 redirect + atomic Redis download & privacy-safe UV counter.
func (s *AppServer) handleDownloadRedirect(c *gin.Context) {
	ctx := c.Request.Context()
	mirrorID, targetURL := s.resolveMirrorURL(ctx, c.Query("mirror"))

	src := strings.ToLower(strings.TrimSpace(c.DefaultQuery("source", "web")))
	switch src {
	case "web", "app", "pwa", "direct":
	default:
		src = "other"
	}

	// Skip counting prefetch / HEAD probes
	if c.Request.Method == http.MethodGet && c.Query("dry") != "1" {
		today := time.Now().Format("2006-01-02")
		// Privacy-preserving anonymous visitor fingerprint (salted SHA-256 prefix, never store raw IP)
		fpHash := sha256.Sum256([]byte("mju-dl-v1|" + c.ClientIP() + "|" + c.GetHeader("User-Agent")))
		fp := hex.EncodeToString(fpHash[:12])

		pipe := s.rdb.Pipeline()
		pipe.Incr(ctx, dlTotalKey)
		pipe.Incr(ctx, dlDailyPrefix+today)
		pipe.Expire(ctx, dlDailyPrefix+today, 120*24*time.Hour)
		pipe.Incr(ctx, dlSourcePrefix+src)
		pipe.Incr(ctx, "mju:stats:dl:mirror:"+mirrorID)
		pipe.PFAdd(ctx, dlUvTotalKey, fp)
		pipe.PFAdd(ctx, dlUvDayPrefix+today, fp)
		pipe.Expire(ctx, dlUvDayPrefix+today, 120*24*time.Hour)
		_, _ = pipe.Exec(ctx)
	}

	c.Header("Cache-Control", "no-store, no-cache, must-revalidate")
	c.Header("X-Mju-Mirror", mirrorID)
	c.Redirect(http.StatusFound, targetURL)
}

func parseRedisInt64(val string) int64 {
	n, _ := strconv.ParseInt(strings.TrimSpace(val), 10, 64)
	return n
}

// GET /api/v1/download/stats — public live download analytics (total, UV, 7-day trend, source breakdown)
func (s *AppServer) handleDownloadStats(c *gin.Context) {
	ctx := c.Request.Context()
	now := time.Now()
	today := now.Format("2006-01-02")

	pipe := s.rdb.Pipeline()
	totalCmd := pipe.Get(ctx, dlTotalKey)
	uvTotalCmd := pipe.PFCount(ctx, dlUvTotalKey)
	todayCmd := pipe.Get(ctx, dlDailyPrefix+today)
	uvTodayCmd := pipe.PFCount(ctx, dlUvDayPrefix+today)
	srcWebCmd := pipe.Get(ctx, dlSourcePrefix+"web")
	srcAppCmd := pipe.Get(ctx, dlSourcePrefix+"app")
	srcPwaCmd := pipe.Get(ctx, dlSourcePrefix+"pwa")

	dayDates := make([]string, 7)
	dayDlCmds := make([]*stringCmdWrapper, 7)
	dayUvCmds := make([]*intCmdWrapper, 7)
	for i := 6; i >= 0; i-- {
		idx := 6 - i
		d := now.AddDate(0, 0, -i).Format("2006-01-02")
		dayDates[idx] = d
		dayDlCmds[idx] = &stringCmdWrapper{cmd: pipe.Get(ctx, dlDailyPrefix+d)}
		dayUvCmds[idx] = &intCmdWrapper{cmd: pipe.PFCount(ctx, dlUvDayPrefix+d)}
	}
	_, _ = pipe.Exec(ctx)

	last7 := make([]DailyDownloadPoint, 7)
	for i := 0; i < 7; i++ {
		dlV, _ := dayDlCmds[i].cmd.Result()
		uvV, _ := dayUvCmds[i].cmd.Result()
		last7[i] = DailyDownloadPoint{
			Date:      dayDates[i],
			Downloads: parseRedisInt64(dlV),
			Unique:    uvV,
		}
	}

	totalStr, _ := totalCmd.Result()
	todayStr, _ := todayCmd.Result()
	uvTotal, _ := uvTotalCmd.Result()
	uvToday, _ := uvTodayCmd.Result()
	webStr, _ := srcWebCmd.Result()
	appStr, _ := srcAppCmd.Result()
	pwaStr, _ := srcPwaCmd.Result()

	qiniuURL := getEnv("QINIU_APK_URL", "")
	c.JSON(http.StatusOK, gin.H{
		"ok":                 true,
		"version":            s.apkVersion,
		"qiniu_enabled":      qiniuURL != "",
		"total_downloads":    parseRedisInt64(totalStr),
		"total_unique_users": uvTotal,
		"today_downloads":    parseRedisInt64(todayStr),
		"today_unique_users": uvToday,
		"by_source": gin.H{
			"web": parseRedisInt64(webStr),
			"app": parseRedisInt64(appStr),
			"pwa": parseRedisInt64(pwaStr),
		},
		"last_7_days": last7,
		"download_url": fmt.Sprintf("/api/v1/download/latest?source=web"),
	})
}

type stringCmdWrapper struct {
	cmd interface{ Result() (string, error) }
}

type intCmdWrapper struct {
	cmd interface{ Result() (int64, error) }
}
