package main

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"strings"
	"time"

	"github.com/gin-gonic/gin"
)

func decodeJWTExpiry(jwtStr string) (expUnix int64, daysLeft float64) {
	parts := strings.Split(strings.TrimSpace(jwtStr), ".")
	if len(parts) < 2 {
		return 0, 0
	}
	raw, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return 0, 0
	}
	var claims map[string]any
	if err := json.Unmarshal(raw, &claims); err != nil {
		return 0, 0
	}
	if expF, ok := claims["exp"].(float64); ok && expF > 0 {
		expUnix = int64(expF)
		rem := time.Until(time.Unix(expUnix, 0)).Hours() / 24.0
		if rem < 0 {
			rem = 0
		}
		return expUnix, float64(int(rem*10)) / 10.0
	}
	return 0, 0
}

// GET /api/v1/admin/overview — private author dashboard telemetry (protected by ADMIN_SECRET)
func (s *AppServer) handleAdminOverview(c *gin.Context) {
	if !s.checkAdminSecret(c) {
		return
	}
	ctx, cancel := context.WithTimeout(c.Request.Context(), 5*time.Second)
	defer cancel()

	// 1. Redis & Python health
	redisStart := time.Now()
	redisOK := s.rdb.Ping(ctx).Err() == nil
	redisMs := time.Since(redisStart).Milliseconds()

	var ragStats map[string]any
	pyStart := time.Now()
	pyOK := false
	if req, err := http.NewRequestWithContext(ctx, http.MethodGet, s.pyWorker+"/internal/rag/stats", nil); err == nil {
		if resp, err := s.httpClient.Do(req); err == nil {
			pyOK = resp.StatusCode == http.StatusOK
			if body, err := io.ReadAll(io.LimitReader(resp.Body, 128*1024)); err == nil {
				_ = json.Unmarshal(body, &ragStats)
			}
			resp.Body.Close()
		}
	}
	pyMs := time.Since(pyStart).Milliseconds()

	// 2. Charger JWT expiry & cached summary
	jwt, _ := s.getChargerToken(ctx)
	expUnix, daysLeft := decodeJWTExpiry(jwt)
	var chargerSnap ChargerRelayResponse
	if raw, err := s.rdb.Get(ctx, chargerCacheKey).Bytes(); err == nil && len(raw) > 0 {
		_ = json.Unmarshal(raw, &chargerSnap)
	}

	// 3. Download stats summary
	now := time.Now()
	today := now.Format("2006-01-02")
	pipe := s.rdb.Pipeline()
	totalCmd := pipe.Get(ctx, dlTotalKey)
	uvTotalCmd := pipe.PFCount(ctx, dlUvTotalKey)
	todayCmd := pipe.Get(ctx, dlDailyPrefix+today)
	uvTodayCmd := pipe.PFCount(ctx, dlUvDayPrefix+today)
	webCmd := pipe.Get(ctx, dlSourcePrefix+"web")
	pwaCmd := pipe.Get(ctx, dlSourcePrefix+"pwa")
	appCmd := pipe.Get(ctx, dlSourcePrefix+"app")
	_, _ = pipe.Exec(ctx)

	totalStr, _ := totalCmd.Result()
	todayStr, _ := todayCmd.Result()
	uvTotal, _ := uvTotalCmd.Result()
	uvToday, _ := uvTodayCmd.Result()
	webStr, _ := webCmd.Result()
	pwaStr, _ := pwaCmd.Result()
	appStr, _ := appCmd.Result()

	expDate := ""
	if expUnix > 0 {
		expDate = time.Unix(expUnix, 0).Format("2006-01-02 15:04")
	}

	calendar, _ := s.loadCalendarConfig(ctx)
	c.JSON(http.StatusOK, gin.H{
		"ok":          true,
		"api_traffic": traffic.report(now),
		"server_time": now.Format("2006-01-02 15:04:05"),
		"version":     s.apkVersion,
		"qiniu_ready": getEnv("QINIU_APK_URL", "") != "",
		"health": gin.H{
			"redis_ok":     redisOK,
			"redis_ms":     redisMs,
			"py_worker_ok": pyOK,
			"py_worker_ms": pyMs,
		},
		"downloads": gin.H{
			"total":        parseRedisInt64(totalStr),
			"unique_total": uvTotal,
			"today":        parseRedisInt64(todayStr),
			"unique_today": uvToday,
			"web":          parseRedisInt64(webStr),
			"pwa":          parseRedisInt64(pwaStr),
			"app":          parseRedisInt64(appStr),
		},
		"charger": gin.H{
			"token_configured": jwt != "",
			"token_exp_date":   expDate,
			"token_days_left":  daysLeft,
			"live_mode":        chargerSnap.LiveMode,
			"updated_at":       chargerSnap.UpdatedAt,
			"summary":          chargerSnap.Summary,
			"notice":           chargerSnap.Notice,
		},
		"rag":      ragStats,
		"calendar": calendar,
	})
}
