package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/gin-gonic/gin"
)

const (
	leshuangBaseURL    = "https://applet.cooleasy.net"
	leshuangTokenKey   = "mju:leshuang:token:v1"
	leshuangCachePref  = "mju:leshuang:status:"
	leshuangDefaultUID = "5b3ba96c-5608-4add-9583-eb637ec83d79"
	leshuangUA         = "Mozilla/5.0 (Linux; Android 11; wv) AppleWebKit/537.36 Chrome/146.0.7680.178 Mobile Safari/537.36 MicroMessenger/8.0.65.2960 Weixin MiniProgramEnv/android"
)

type WasherItem struct {
	SN               int    `json:"sn"`
	TypeName         string `json:"type_name"`
	Address          string `json:"address"`
	Online           bool   `json:"online"`
	StateCode        int    `json:"state_code"`
	StateLabel       string `json:"state_label"`
	RemainingMinutes int    `json:"remaining_minutes"`
}

func unwrapLeshuangJSON(raw []byte) (map[string]any, error) {
	var top map[string]any
	if err := json.Unmarshal(raw, &top); err != nil {
		return nil, err
	}
	if d, ok := top["Data"].(map[string]any); ok {
		return d, nil
	}
	if d, ok := top["data"].(map[string]any); ok {
		return d, nil
	}
	return top, nil
}

func (s *AppServer) getLeshuangToken(ctx context.Context, forceRefresh bool) (string, error) {
	if !forceRefresh {
		if tok, err := s.rdb.Get(ctx, leshuangTokenKey).Result(); err == nil && tok != "" {
			return tok, nil
		}
	}
	uid := getEnv("LESHUANG_READONLY_UID", leshuangDefaultUID)
	endpoint := fmt.Sprintf("%s/Login/CheckUserPlusLogin?userId=%s", leshuangBaseURL, url.QueryEscape(uid))
	reqCtx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()

	req, err := http.NewRequestWithContext(reqCtx, http.MethodGet, endpoint, nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", leshuangUA)
	resp, err := s.httpClient.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()

	body, _ := io.ReadAll(io.LimitReader(resp.Body, 128*1024))
	data, err := unwrapLeshuangJSON(body)
	if err != nil {
		return "", err
	}
	tok, _ := data["LoginStatusId"].(string)
	tok = strings.TrimSpace(tok)
	if tok == "" {
		return "", fmt.Errorf("failed to issue leshuang readonly token")
	}
	_ = s.rdb.Set(ctx, leshuangTokenKey, tok, 6*time.Hour).Err()
	return tok, nil
}

func (s *AppServer) fetchOneWasher(ctx context.Context, token string, sn int) (WasherItem, error) {
	endpoint := fmt.Sprintf("%s/Home/GetPriceList?machineSn=%d&payName=wxPay&loginStatusId=%s", leshuangBaseURL, sn, url.QueryEscape(token))
	reqCtx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()

	req, err := http.NewRequestWithContext(reqCtx, http.MethodGet, endpoint, nil)
	if err != nil {
		return WasherItem{}, err
	}
	req.Header.Set("User-Agent", leshuangUA)
	req.Header.Set("Cookie", "loginStatusId="+token)

	resp, err := s.httpClient.Do(req)
	if err != nil {
		return WasherItem{}, err
	}
	defer resp.Body.Close()

	body, _ := io.ReadAll(io.LimitReader(resp.Body, 256*1024))
	var top map[string]any
	if err := json.Unmarshal(body, &top); err != nil {
		return WasherItem{}, err
	}
	data, _ := top["data"].(map[string]any)
	pick := func(key string) any {
		if data != nil {
			if v, ok := data[key]; ok && v != nil {
				return v
			}
		}
		return top[key]
	}

	item := WasherItem{SN: sn, TypeName: "洗衣机"}
	if v, ok := pick("MachineTypeName").(string); ok && v != "" {
		item.TypeName = v
	}
	if v, ok := pick("Address").(string); ok && v != "" {
		item.Address = v
	}
	if v, ok := pick("IsOnlineMachine").(bool); ok {
		item.Online = v
	}
	if v, ok := pick("MachineStatus").(float64); ok {
		item.StateCode = int(v)
	}
	if v, ok := pick("MachineStatusMsg").(string); ok && v != "" {
		item.StateLabel = v
	} else {
		switch item.StateCode {
		case 1:
			item.StateLabel = "空闲"
		case 2:
			item.StateLabel = "运行中"
		default:
			item.StateLabel = "待机/空闲"
		}
	}
	if v, ok := pick("RemainingTimeL").(float64); ok {
		item.RemainingMinutes = int(v)
	}
	return item, nil
}

// GET /api/v1/washers/status?sns=272525,272526 — Go concurrent query + Redis 30s cache
func (s *AppServer) handleWasherStatus(c *gin.Context) {
	ctx := c.Request.Context()
	rawSns := strings.TrimSpace(c.DefaultQuery("sns", "801714,801715,801716"))
	force := c.Query("refresh") == "1"
	if len(rawSns) > 512 {
		c.JSON(400, gin.H{"ok": false, "error": "invalid sns parameter"})
		return
	}
	parts := strings.Split(rawSns, ",")
	seen := map[int]bool{}
	sns := make([]int, 0, len(parts))
	for _, p := range parts {
		if n, err := strconv.Atoi(strings.TrimSpace(p)); err == nil && n > 0 && !seen[n] {
			seen[n] = true
			sns = append(sns, n)
			if len(sns) >= 20 {
				break
			}
		}
	}
	if len(sns) == 0 {
		c.JSON(http.StatusBadRequest, gin.H{"ok": false, "error": "invalid sns parameter"})
		return
	}

	sort.Ints(sns)
	keys := make([]string, len(sns))
	for i, n := range sns {
		keys[i] = strconv.Itoa(n)
	}
	cacheKey := leshuangCachePref + strings.Join(keys, ",")
	if !force || s.rdb.TTL(ctx, cacheKey).Val() > 20*time.Second {
		if cached, err := s.rdb.Get(ctx, cacheKey).Bytes(); err == nil && len(cached) > 0 {
			var items []WasherItem
			if json.Unmarshal(cached, &items) == nil {
				c.JSON(http.StatusOK, gin.H{"ok": true, "from_cache": true, "machines": items})
				return
			}
		}
	}

	val, err, _ := s.sf.Do(cacheKey, func() (any, error) {
		if !acquire(washerBatches) {
			return nil, errBusy
		}
		defer func() { <-washerBatches }()
		ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
		defer cancel()
		token, err, _ := s.sf.Do("washer-token", func() (any, error) { return s.getLeshuangToken(ctx, false) })
		if err != nil {
			return nil, err
		}
		out := make([]WasherItem, 0, len(sns))
		var mu sync.Mutex
		var wg sync.WaitGroup
		tok := token.(string)
		sem := make(chan struct{}, 3)
		for _, sn := range sns {
			wg.Add(1)
			go func(code int) {
				defer wg.Done()
				sem <- struct{}{}
				defer func() { <-sem }()
				if item, err := s.fetchOneWasher(ctx, tok, code); err == nil {
					mu.Lock()
					out = append(out, item)
					mu.Unlock()
				}
			}(sn)
		}
		wg.Wait()
		sort.Slice(out, func(i, j int) bool { return out[i].SN < out[j].SN })
		if len(out) == 0 {
			return nil, fmt.Errorf("洗衣机状态暂不可用")
		}
		if raw, err := json.Marshal(out); err == nil && len(out) == len(sns) {
			_ = s.rdb.Set(context.Background(), cacheKey, raw, 30*time.Second).Err()
		}
		return out, nil
	})
	if err == errBusy {
		busy(c)
		return
	}
	if err != nil {
		c.JSON(http.StatusBadGateway, gin.H{"ok": false, "error": err.Error()})
		return
	}
	c.JSON(http.StatusOK, gin.H{"ok": true, "from_cache": false, "machines": val.([]WasherItem)})
}
