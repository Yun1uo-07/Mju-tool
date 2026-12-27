package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/gin-gonic/gin"
)

const (
	chargerUpstreamBase = "https://www.washpayer.com"
	chargerCacheKey     = "mju:charger:snapshot:v1"
	chargerTokenKey     = "mju:charger:token:v1"
	chargerCacheTTL     = 2 * time.Minute
)

var jwtPattern = regexp.MustCompile(`eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}`)

type ChargerMeta struct {
	LogicalCode string `json:"logicalCode"`
	GroupName   string `json:"groupName"`
	GroupID     string `json:"groupId"`
}

type ChargerPort struct {
	PortNo   int    `json:"portNo"`
	PortName string `json:"portName"`
	Status   string `json:"status"`
}

type ChargerDeviceStatus struct {
	LogicalCode string        `json:"logicalCode"`
	GroupName   string        `json:"groupName"`
	GroupID     string        `json:"groupId"`
	Address     string        `json:"address"`
	DevName     string        `json:"devName"`
	Online      bool          `json:"online"`
	Signal      int           `json:"signal"`
	Ports       []ChargerPort `json:"ports"`
	UpdatedAt   int64         `json:"updatedAt"`
	Error       string        `json:"error,omitempty"`
}

type ChargerRelayResponse struct {
	OK        bool                  `json:"ok"`
	UpdatedAt int64                 `json:"updatedAt"`
	FromCache bool                  `json:"fromCache"`
	LiveMode  bool                  `json:"liveMode"`
	Summary   ChargerSummary        `json:"summary"`
	Devices   []ChargerDeviceStatus `json:"devices"`
	Notice    string                `json:"notice,omitempty"`
	Error     string                `json:"error,omitempty"`
}

type ChargerSummary struct {
	TotalPiles  int `json:"totalPiles"`
	OnlinePiles int `json:"onlinePiles"`
	TotalPorts  int `json:"totalPorts"`
	FreePorts   int `json:"freePorts"`
}

var mjuChargers = []ChargerMeta{
	// 闽江一区二（8 台）
	{"G581388", "闽江一区二", "661e0de97a7624a813a736c8"},
	{"G581390", "闽江一区二", "661e0de97a7624a813a736c8"},
	{"G581398", "闽江一区二", "661e0de97a7624a813a736c8"},
	{"G581399", "闽江一区二", "661e0de97a7624a813a736c8"},
	{"G581401", "闽江一区二", "661e0de97a7624a813a736c8"},
	{"G581402", "闽江一区二", "661e0de97a7624a813a736c8"},
	{"G581403", "闽江一区二", "661e0de97a7624a813a736c8"},
	{"G581450", "闽江一区二", "661e0de97a7624a813a736c8"},
	// 闽江二区一（6 台）
	{"G581389", "闽江二区一", "661e0e0e7a7624a813a97804"},
	{"G581395", "闽江二区一", "661e0e0e7a7624a813a97804"},
	{"G581396", "闽江二区一", "661e0e0e7a7624a813a97804"},
	{"G581397", "闽江二区一", "661e0e0e7a7624a813a97804"},
	{"G581404", "闽江二区一", "661e0e0e7a7624a813a97804"},
	{"G581405", "闽江二区一", "661e0e0e7a7624a813a97804"},
	// 闽江二区三（物业处）（3 台）
	{"G581391", "闽江二区三（物业处）", "661e0e397a7624a813ac1fbd"},
	{"G581392", "闽江二区三（物业处）", "661e0e397a7624a813ac1fbd"},
	{"G581408", "闽江二区三（物业处）", "661e0e397a7624a813ac1fbd"},
	// 闽江三区七（6 台）
	{"G581393", "闽江三区七", "661e0f407a7624a813bbf796"},
	{"G581394", "闽江三区七", "661e0f407a7624a813bbf796"},
	{"G581400", "闽江三区七", "661e0f407a7624a813bbf796"},
	{"G581407", "闽江三区七", "661e0f407a7624a813bbf796"},
	{"G581410", "闽江三区七", "661e0f407a7624a813bbf796"},
	{"G581420", "闽江三区七", "661e0f407a7624a813bbf796"},
}

func extractChargerJWT(raw string) string {
	s := strings.TrimSpace(raw)
	if m := jwtPattern.FindString(s); m != "" {
		return m
	}
	return s
}

func (s *AppServer) getChargerToken(ctx context.Context) (jwt string, rawCookie string) {
	if val, err := s.rdb.Get(ctx, chargerTokenKey).Result(); err == nil && strings.TrimSpace(val) != "" {
		trimmed := strings.TrimSpace(val)
		jwt = extractChargerJWT(trimmed)
		if strings.Contains(trimmed, "=") && strings.Contains(trimmed, ";") {
			rawCookie = trimmed
		}
		return jwt, rawCookie
	}
	envRaw := strings.TrimSpace(os.Getenv("CHARGER_JWT"))
	if envRaw != "" {
		return extractChargerJWT(envRaw), strings.TrimSpace(os.Getenv("CHARGER_COOKIE"))
	}
	return "", ""
}

func (s *AppServer) fetchOneChargerPile(ctx context.Context, meta ChargerMeta, jwt, rawCookie string) (ChargerDeviceStatus, bool, bool) {
	nowMs := time.Now().UnixMilli()
	dev := ChargerDeviceStatus{
		LogicalCode: meta.LogicalCode,
		GroupName:   meta.GroupName,
		GroupID:     meta.GroupID,
		Address:     "闽江学院",
		DevName:     "智能C型充电桩",
		UpdatedAt:   nowMs,
		Ports:       []ChargerPort{},
	}

	reqCtx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()

	endpoint := fmt.Sprintf("%s/user/device/refreshPortStatus?logicalCode=%s", chargerUpstreamBase, url.QueryEscape(meta.LogicalCode))
	req, err := http.NewRequestWithContext(reqCtx, http.MethodGet, endpoint, nil)
	if err != nil {
		dev.Error = err.Error()
		return dev, false, false
	}

	cookie := rawCookie
	if cookie == "" {
		cookie = fmt.Sprintf("jwt_auth_domain=MyUser; MyUser_session_id=%s", jwt)
	}
	req.Header.Set("Accept", "application/json, text/plain, */*")
	req.Header.Set("platform", "h5")
	req.Header.Set("jwt-auth-domain", "MyUser")
	req.Header.Set("jwt-token", jwt)
	req.Header.Set("Cookie", cookie)
	req.Header.Set("Origin", chargerUpstreamBase)
	req.Header.Set("Referer", chargerUpstreamBase+"/user/index.html")
	req.Header.Set("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36 MicroMessenger/8.0.50")

	resp, err := s.httpClient.Do(req)
	if err != nil {
		dev.Error = "网络超时"
		return dev, false, false
	}
	defer resp.Body.Close()

	if resp.StatusCode == http.StatusUnauthorized || resp.StatusCode == http.StatusForbidden {
		dev.Error = "Token已过期"
		return dev, true, false
	}
	if resp.StatusCode >= 400 {
		dev.Error = fmt.Sprintf("HTTP %d", resp.StatusCode)
		return dev, false, false
	}

	body, err := io.ReadAll(io.LimitReader(resp.Body, 256*1024))
	if err != nil {
		dev.Error = "读取失败"
		return dev, false, false
	}

	var parsed map[string]any
	if err := json.Unmarshal(body, &parsed); err != nil {
		dev.Error = "非JSON响应"
		return dev, false, false
	}

	if resNum, ok := parsed["result"].(float64); ok && int(resNum) == 0 {
		desc, _ := parsed["description"].(string)
		if strings.Contains(desc, "频繁") {
			dev.Error = desc
			return dev, false, true
		}
		if desc == "" {
			desc = "查询失败"
		}
		dev.Error = desc
		return dev, false, false
	}

	payload, _ := parsed["payload"].(map[string]any)
	devType, _ := payload["devType"].(map[string]any)
	if name, ok := devType["name"].(string); ok && name != "" {
		dev.DevName = name
	}
	if sig, ok := payload["signal"].(float64); ok {
		dev.Signal = int(sig)
	}
	if onl, ok := payload["online"].(float64); ok {
		dev.Online = int(onl) == 1
	} else if onlB, ok := devType["online"].(bool); ok {
		dev.Online = onlB
	} else {
		dev.Online = true
	}

	if ci, ok := devType["chargeIndex"].(map[string]any); ok {
		ports := make([]ChargerPort, 0, len(ci))
		for k, rawV := range ci {
			vm, _ := rawV.(map[string]any)
			pName, _ := vm["portName"].(string)
			if pName == "" {
				pName = k
			}
			pStatus, _ := vm["status"].(string)
			if pStatus == "" {
				pStatus = "busy"
			}
			pNo, err := strconv.Atoi(pName)
			if err != nil {
				pNo, _ = strconv.Atoi(k)
			}
			if pNo == 0 {
				pNo = 999
			}
			ports = append(ports, ChargerPort{
				PortNo:   pNo,
				PortName: pName,
				Status:   pStatus,
			})
		}
		sort.Slice(ports, func(i, j int) bool { return ports[i].PortNo < ports[j].PortNo })
		dev.Ports = ports
	}
	return dev, false, false
}

func summarizeChargers(devices []ChargerDeviceStatus) ChargerSummary {
	sum := ChargerSummary{TotalPiles: len(devices)}
	for _, d := range devices {
		if d.Online {
			sum.OnlinePiles++
		}
		if len(d.Ports) == 0 {
			sum.TotalPorts += 10
		} else {
			sum.TotalPorts += len(d.Ports)
			for _, p := range d.Ports {
				st := strings.ToLower(p.Status)
				if st == "free" || st == "idle" || st == "0" || st == "available" {
					sum.FreePorts++
				}
			}
		}
	}
	return sum
}

func (s *AppServer) buildCatalogOnlySnapshot(notice string) ChargerRelayResponse {
	nowMs := time.Now().UnixMilli()
	devs := make([]ChargerDeviceStatus, 0, len(mjuChargers))
	for _, m := range mjuChargers {
		devs = append(devs, ChargerDeviceStatus{
			LogicalCode: m.LogicalCode,
			GroupName:   m.GroupName,
			GroupID:     m.GroupID,
			Address:     "闽江学院",
			DevName:     "智能C型充电桩",
			Online:      true,
			Ports:       []ChargerPort{},
			UpdatedAt:   nowMs,
		})
	}
	return ChargerRelayResponse{
		OK:        true,
		UpdatedAt: nowMs,
		FromCache: false,
		LiveMode:  false,
		Summary:   summarizeChargers(devs),
		Devices:   devs,
		Notice:    notice,
	}
}

func (s *AppServer) refreshChargerSnapshot(ctx context.Context) (ChargerRelayResponse, error) {
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	snap, err := s.pollChargers(ctx)
	if err == nil {
		ttl := chargerCacheTTL + 15*time.Second
		if !snap.LiveMode {
			ttl = 45 * time.Second
		}
		if raw, e := json.Marshal(snap); e == nil {
			_ = s.rdb.Set(ctx, chargerCacheKey, raw, ttl).Err()
		}
	}
	return snap, err
}

func (s *AppServer) pollChargers(ctx context.Context) (ChargerRelayResponse, error) {
	jwt, rawCookie := s.getChargerToken(ctx)
	if jwt == "" {
		return s.buildCatalogOnlySnapshot("服务端尚未配置只读 CHARGER_JWT，当前展示 23 台 230 口静态目录；管理员可通过 App 一键热更新 /api/admin/token 激活全校实时空口。"), nil
	}

	results := make([]ChargerDeviceStatus, len(mjuChargers))
	sem := make(chan struct{}, 4) // 4-way gentle concurrency to protect upstream rate quota
	var wg sync.WaitGroup
	var mu sync.Mutex
	authFailed := false
	rateLimited := false

	for i, meta := range mjuChargers {
		wg.Add(1)
		go func(idx int, m ChargerMeta) {
			defer wg.Done()
			sem <- struct{}{}
			defer func() {
				time.Sleep(250 * time.Millisecond)
				<-sem
			}()
			mu.Lock()
			stop := authFailed || rateLimited
			mu.Unlock()
			if stop {
				results[idx] = ChargerDeviceStatus{
					LogicalCode: m.LogicalCode, GroupName: m.GroupName, GroupID: m.GroupID,
					Address: "闽江学院", DevName: "智能C型充电桩", UpdatedAt: time.Now().UnixMilli(), Ports: []ChargerPort{},
				}
				return
			}
			dev, isAuthErr, isRL := s.fetchOneChargerPile(ctx, m, jwt, rawCookie)
			results[idx] = dev
			if isAuthErr || isRL {
				mu.Lock()
				if isAuthErr {
					authFailed = true
				}
				if isRL {
					rateLimited = true
				}
				mu.Unlock()
			}
		}(i, meta)
	}
	wg.Wait()

	if authFailed {
		return s.buildCatalogOnlySnapshot("服务端 CHARGER_JWT 已过期（401），请通过 App 管理员入口热更新 /api/admin/token。"), nil
	}

	notice := ""
	if rateLimited {
		notice = "上游触发短暂限流，已自动保留其余桩实时状态。"
	}
	snap := ChargerRelayResponse{
		OK:        true,
		UpdatedAt: time.Now().UnixMilli(),
		FromCache: false,
		LiveMode:  true,
		Summary:   summarizeChargers(results),
		Devices:   results,
		Notice:    notice,
	}
	if snap.Summary.OnlinePiles == 0 && snap.Summary.FreePorts == 0 {
		return s.buildCatalogOnlySnapshot("暂时未获取到可用的实时状态，当前仅展示设备目录。"), nil
	}
	return snap, nil
}

// GET /api/status (100% compatible with Android ChargerApi.kt) & GET /api/v1/chargers/status
func (s *AppServer) handleChargerStatus(c *gin.Context) {
	ctx := c.Request.Context()
	zone := strings.TrimSpace(c.Query("zone"))
	force := c.Query("refresh") == "1"

	var snap ChargerRelayResponse
	var found bool

	if raw, e := s.rdb.Get(ctx, chargerCacheKey).Bytes(); e == nil && json.Unmarshal(raw, &snap) == nil {
		if !force || time.Since(time.UnixMilli(snap.UpdatedAt)) < 30*time.Second {
			snap.FromCache = true
			found = true
		}
	}

	if !found {
		val, err, _ := s.sf.Do("charger-snapshot", func() (any, error) {
			return s.refreshChargerSnapshot(context.Background())
		})
		if err != nil {
			c.JSON(http.StatusInternalServerError, gin.H{"ok": false, "error": err.Error()})
			return
		}
		snap = val.(ChargerRelayResponse)
	}

	if zone != "" {
		filtered := make([]ChargerDeviceStatus, 0)
		for _, d := range snap.Devices {
			if d.GroupName == zone {
				filtered = append(filtered, d)
			}
		}
		snap.Devices = filtered
		snap.Summary = summarizeChargers(filtered)
	}

	c.JSON(http.StatusOK, snap)
}

type AdminTokenReq struct {
	Token string `json:"token" binding:"required"`
}

// POST /api/admin/token — 100% compatible with Android ChargerApi.updateRelayAdminToken()
func (s *AppServer) handleChargerAdminToken(c *gin.Context) {
	expected := strings.TrimSpace(os.Getenv("ADMIN_SECRET"))
	if expected == "" {
		c.JSON(http.StatusServiceUnavailable, gin.H{
			"ok":    false,
			"error": "服务端未设置 ADMIN_SECRET 环境变量，已禁用热更新接口",
		})
		return
	}

	got := strings.TrimSpace(c.GetHeader("X-Admin-Secret"))
	if got == "" {
		auth := strings.TrimSpace(c.GetHeader("Authorization"))
		got = strings.TrimSpace(strings.TrimPrefix(auth, "Bearer "))
	}
	if got != expected {
		c.JSON(http.StatusUnauthorized, gin.H{
			"ok":    false,
			"error": "管理口令（ADMIN_SECRET）不正确",
		})
		return
	}

	var req AdminTokenReq
	if err := c.ShouldBindJSON(&req); err != nil || strings.TrimSpace(req.Token) == "" {
		c.JSON(http.StatusBadRequest, gin.H{"ok": false, "error": "请提供有效的 token 字段"})
		return
	}

	jwt := extractChargerJWT(req.Token)
	if !strings.HasPrefix(jwt, "eyJ") {
		c.JSON(http.StatusBadRequest, gin.H{"ok": false, "error": "未识别到合法 JWT（需包含 eyJ...）"})
		return
	}

	if err := s.rdb.Set(c.Request.Context(), chargerTokenKey, strings.TrimSpace(req.Token), 0).Err(); err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"ok": false, "error": "Redis 持久化 Token 失败"})
		return
	}
	_ = s.rdb.Del(c.Request.Context(), chargerCacheKey).Err()

	// Trigger immediate async warm-up of 23 campus piles
	go func() {
		_, _, _ = s.sf.Do("charger-snapshot", func() (any, error) { return s.refreshChargerSnapshot(context.Background()) })
	}()

	c.JSON(http.StatusOK, gin.H{
		"ok":      true,
		"message": "中转服务 Token 热更新成功，正在后台刷新全校 23 台充电桩实时空口",
	})
}

// startChargerDaemon periodically refreshes all 23 campus chargers every 2 minutes when a token is present.
func (s *AppServer) startChargerDaemon(ctx context.Context) {
	runOnce := func() {
		jwt, _ := s.getChargerToken(ctx)
		if jwt == "" {
			return
		}
		_, _, _ = s.sf.Do("charger-snapshot", func() (any, error) {
			return s.refreshChargerSnapshot(ctx)
		})
	}

	// Initial warm-up shortly after boot
	select {
	case <-ctx.Done():
		return
	case <-time.After(5 * time.Second):
		runOnce()
	}

	ticker := time.NewTicker(2 * time.Minute)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			runOnce()
		}
	}
}

// GET /api/v1/chargers/token-status — safe status probe without exposing JWT plaintext
func (s *AppServer) handleChargerTokenStatus(c *gin.Context) {
	ctx := c.Request.Context()
	jwt, _ := s.getChargerToken(ctx)
	var snap ChargerRelayResponse
	hasSnap := false
	if raw, err := s.rdb.Get(ctx, chargerCacheKey).Bytes(); err == nil && len(raw) > 0 {
		if json.Unmarshal(raw, &snap) == nil {
			hasSnap = true
		}
	}
	c.JSON(http.StatusOK, gin.H{
		"ok":               true,
		"token_configured": jwt != "",
		"live_mode":        hasSnap && snap.LiveMode,
		"updated_at":       snap.UpdatedAt,
		"summary":          snap.Summary,
		"notice":           snap.Notice,
	})
}
