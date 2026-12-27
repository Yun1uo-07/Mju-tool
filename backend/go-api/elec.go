package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/gin-gonic/gin"
)

const (
	whqBaseURL     = "https://www.weihouqin.cn/agent/app/index.php"
	whqQueryURL    = whqBaseURL + "?i=191&c=entry&op=getelec&do=rechargeelec&m=maihu_yktservice"
	whqDaysURL     = whqBaseURL + "?i=191&c=entry&op=getelecday&do=rechargeelec&m=maihu_yktservice"
	whqCachePrefix = "mju:elec:v1:"
	whqCacheTTL    = 5 * time.Minute
)

var elecBalanceRe = regexp.MustCompile(`(-?\d+(?:\.\d+)?)`)

type ElecDayUsage struct {
	Date string  `json:"date"`
	Kwh  float64 `json:"kwh"`
}

type ElecQueryResp struct {
	OK        bool           `json:"ok"`
	Balance   float64        `json:"balance"`
	Raw       string         `json:"raw"`
	Days      []ElecDayUsage `json:"days"`
	FromCache bool           `json:"from_cache"`
	UpdatedAt int64          `json:"updated_at"`
	Error     string         `json:"error,omitempty"`
}

func (s *AppServer) postWhqForm(ctx context.Context, endpoint, areaID, buildingID, roomID string) ([]byte, error) {
	reqCtx, cancel := context.WithTimeout(ctx, 12*time.Second)
	defer cancel()

	form := url.Values{}
	form.Add("room_id[]", areaID)
	form.Add("room_id[]", buildingID)
	form.Add("room_id[]", roomID)

	req, err := http.NewRequestWithContext(reqCtx, http.MethodPost, endpoint, strings.NewReader(form.Encode()))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("Accept", "application/json, text/javascript, */*; q=0.01")
	req.Header.Set("X-Requested-With", "XMLHttpRequest")
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")

	resp, err := s.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()

	if resp.StatusCode >= 400 {
		return nil, fmt.Errorf("电费接口异常：HTTP %d", resp.StatusCode)
	}
	return io.ReadAll(io.LimitReader(resp.Body, 256*1024))
}

func parseWhqBalance(body []byte) (float64, string, error) {
	trimmed := strings.TrimSpace(string(body))
	if !strings.HasPrefix(trimmed, "{") {
		return 0, "", fmt.Errorf("电费接口返回非 JSON 内容，请稍后重试")
	}
	var m map[string]any
	if err := json.Unmarshal([]byte(trimmed), &m); err != nil {
		return 0, "", fmt.Errorf("电费响应解析失败")
	}
	ok1, _ := m["sucess"].(bool)
	ok2, _ := m["success"].(bool)
	elecStr, _ := m["elec"].(string)
	if !ok1 && !ok2 {
		msg := elecStr
		if msg == "" {
			msg, _ = m["msg"].(string)
		}
		if msg == "" {
			msg, _ = m["message"].(string)
		}
		if msg == "" {
			msg = "电费查询失败"
		}
		return 0, "", fmt.Errorf("%s", msg)
	}
	if strings.Contains(elecStr, "未查到") {
		return 0, "", fmt.Errorf("该房间暂无电量数据，请确认房间号")
	}
	match := elecBalanceRe.FindStringSubmatch(elecStr)
	if len(match) < 2 {
		return 0, "", fmt.Errorf("未解析到有效电量：%s", elecStr)
	}
	bal, err := strconv.ParseFloat(match[1], 64)
	if err != nil {
		return 0, "", fmt.Errorf("电量数值转换失败")
	}
	return bal, elecStr, nil
}

func parseWhqDays(body []byte) []ElecDayUsage {
	trimmed := strings.TrimSpace(string(body))
	if !strings.HasPrefix(trimmed, "{") {
		return []ElecDayUsage{}
	}
	var m map[string]any
	if err := json.Unmarshal([]byte(trimmed), &m); err != nil {
		return []ElecDayUsage{}
	}
	if code, ok := m["code"].(float64); !ok || int(code) != 0 {
		return []ElecDayUsage{}
	}
	rawList, ok := m["list"].([]any)
	if !ok {
		return []ElecDayUsage{}
	}
	out := make([]ElecDayUsage, 0, len(rawList))
	for _, it := range rawList {
		obj, ok := it.(map[string]any)
		if !ok {
			continue
		}
		dateStr, _ := obj["elecdate"].(string)
		if dateStr == "" {
			continue
		}
		kwh := 0.0
		switch v := obj["useelec"].(type) {
		case string:
			kwh, _ = strconv.ParseFloat(strings.TrimSpace(v), 64)
		case float64:
			kwh = v
		}
		out = append(out, ElecDayUsage{Date: dateStr, Kwh: kwh})
	}
	return out
}

// GET /api/v1/elec/query?area_id=1&building_id=1&room_id=10000&days=1
// Zero-login public dorm electricity query with Redis 5-minute room cache + singleflight.
func (s *AppServer) handleElecQuery(c *gin.Context) {
	ctx := c.Request.Context()
	areaID := strings.TrimSpace(c.Query("area_id"))
	buildingID := strings.TrimSpace(c.Query("building_id"))
	roomID := strings.TrimSpace(c.Query("room_id"))
	withDays := c.DefaultQuery("days", "1") != "0"
	force := c.Query("refresh") == "1"

	if areaID == "" || buildingID == "" || roomID == "" {
		c.JSON(http.StatusBadRequest, ElecQueryResp{OK: false, Error: "请先选择宿舍区、楼栋和房间"})
		return
	}
	if len(areaID) > 16 || len(buildingID) > 16 || len(roomID) > 16 {
		c.JSON(http.StatusBadRequest, ElecQueryResp{OK: false, Error: "房间参数格式异常"})
		return
	}

	if strings.Contains(areaID+buildingID+roomID, ":") {
		c.JSON(400, ElecQueryResp{Error: "房间参数格式异常"})
		return
	}
	// Balance and history share the same room identity but expire independently.
	key := whqCachePrefix + areaID + ":" + buildingID + ":" + roomID
	cached := func(ctx context.Context) (ElecQueryResp, bool) {
		var r ElecQueryResp
		raw, err := s.rdb.Get(ctx, key+":balance").Bytes()
		if err != nil || json.Unmarshal(raw, &r) != nil || !r.OK ||
			(force && time.Since(time.UnixMilli(r.UpdatedAt)) >= 15*time.Second) {
			return r, false
		}
		r.FromCache = true
		return r, true
	}
	res, hit := cached(ctx)
	if !hit {
		val, err, _ := s.sf.Do(key+":balance", func() (any, error) {
			ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
			defer cancel()
			if r, ok := cached(ctx); ok {
				return r, nil
			}
			if !acquireElectricity(ctx) {
				return nil, errBusy
			}
			defer func() { <-elecSlots }()
			body, err := s.postWhqForm(ctx, whqQueryURL, areaID, buildingID, roomID)
			if err != nil {
				return nil, fmt.Errorf("电费接口暂时不可用")
			}
			balance, text, err := parseWhqBalance(body)
			if err != nil {
				return nil, err
			}
			r := ElecQueryResp{OK: true, Balance: balance, Raw: text, Days: []ElecDayUsage{}, UpdatedAt: time.Now().UnixMilli()}
			if data, e := json.Marshal(r); e == nil {
				_ = s.rdb.Set(ctx, key+":balance", data, whqCacheTTL).Err()
			}
			return r, nil
		})
		if err == errBusy {
			busy(c)
			return
		}
		if err != nil {
			c.JSON(502, ElecQueryResp{Error: err.Error()})
			return
		}
		res = val.(ElecQueryResp)
	}
	if withDays && ctx.Err() == nil {
		val, err, _ := s.sf.Do(key+":days", func() (any, error) {
			ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
			defer cancel()
			var days []ElecDayUsage
			if data, e := s.rdb.Get(ctx, key+":days").Bytes(); e == nil && json.Unmarshal(data, &days) == nil && len(days) > 0 {
				return days, nil
			}
			if !acquireElectricity(ctx) {
				return nil, errBusy
			}
			defer func() { <-elecSlots }()
			body, err := s.postWhqForm(ctx, whqDaysURL, areaID, buildingID, roomID)
			if err != nil {
				return nil, err
			}
			days = parseWhqDays(body)
			if data, e := json.Marshal(days); e == nil && len(days) > 0 {
				_ = s.rdb.Set(ctx, key+":days", data, whqCacheTTL).Err()
			}
			return days, nil
		})
		// History is optional. Always return a valid balance when it succeeds.
		if err == nil {
			res.Days = val.([]ElecDayUsage)
		}
	}
	c.JSON(200, res)
}
