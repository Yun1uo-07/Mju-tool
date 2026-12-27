package main

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"time"

	"github.com/gin-gonic/gin"
	"github.com/redis/go-redis/v9"
)

const calendarConfigKey = "mju:config:calendar:v1"

type SchoolCalendarConfig struct {
	TermName    string `json:"term_name"`
	TermStart   string `json:"term_start"` // YYYY-MM-DD (Monday of Week 1)
	TotalWeeks  int    `json:"total_weeks"`
	CurrentWeek int    `json:"current_week"`
	UpdatedAt   string `json:"updated_at"`
}

type AdminSetCalendarReq struct {
	TermName   string `json:"term_name"`
	TermStart  string `json:"term_start" binding:"required"`
	TotalWeeks int    `json:"total_weeks"`
}

var campusZone = func() *time.Location {
	loc, err := time.LoadLocation("Asia/Shanghai")
	if err != nil {
		return time.FixedZone("CST", 8*3600)
	}
	return loc
}()

func shanghaiLocation() *time.Location { return campusZone }

func calcWeekFromStart(termStart string, totalWeeks int) int {
	if totalWeeks <= 0 {
		totalWeeks = 20
	}
	loc := shanghaiLocation()
	start, err := time.ParseInLocation("2006-01-02", termStart, loc)
	if err != nil {
		return 1
	}
	now := time.Now().In(loc)
	today := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, loc)
	diffDays := int(today.Sub(start).Hours() / 24)
	if diffDays < 0 {
		return 1
	}
	w := diffDays/7 + 1
	if w < 1 {
		return 1
	}
	if w > totalWeeks {
		return totalWeeks
	}
	return w
}

func defaultCalendarConfig() SchoolCalendarConfig {
	loc := shanghaiLocation()
	now := time.Now().In(loc)
	y := now.Year()
	m := int(now.Month())

	var termName, termStart string
	if m >= 8 {
		termName = time.Date(y, 9, 1, 0, 0, 0, 0, loc).Format("2006") + "-" + time.Date(y+1, 1, 1, 0, 0, 0, 0, loc).Format("2006") + " 第1学期"
		base := time.Date(y, 9, 1, 0, 0, 0, 0, loc)
		wd := int(base.Weekday())
		if wd == 0 {
			wd = 7
		}
		monday := base.AddDate(0, 0, -(wd - 1))
		termStart = monday.Format("2006-01-02")
	} else {
		termName = time.Date(y-1, 9, 1, 0, 0, 0, 0, loc).Format("2006") + "-" + time.Date(y, 1, 1, 0, 0, 0, 0, loc).Format("2006") + " 第2学期"
		base := time.Date(y, 2, 24, 0, 0, 0, 0, loc)
		wd := int(base.Weekday())
		if wd == 0 {
			wd = 7
		}
		monday := base.AddDate(0, 0, -(wd - 1))
		termStart = monday.Format("2006-01-02")
	}

	if envStart := getEnv("TERM_START_DATE", ""); envStart != "" {
		termStart = envStart
	}
	if envName := getEnv("TERM_NAME", ""); envName != "" {
		termName = envName
	}

	cfg := SchoolCalendarConfig{
		TermName:   termName,
		TermStart:  termStart,
		TotalWeeks: 20,
		UpdatedAt:  "",
	}
	cfg.CurrentWeek = calcWeekFromStart(cfg.TermStart, cfg.TotalWeeks)
	return cfg
}

func (s *AppServer) loadCalendarConfig(ctx context.Context) (SchoolCalendarConfig, error) {
	cfg := defaultCalendarConfig()
	raw, err := s.rdb.Get(ctx, calendarConfigKey).Bytes()
	if err != nil && err != redis.Nil {
		return cfg, err
	}
	if len(raw) > 0 {
		var saved SchoolCalendarConfig
		if err := json.Unmarshal(raw, &saved); err == nil && saved.TermStart != "" {
			if saved.TermName != "" {
				cfg.TermName = saved.TermName
			}
			cfg.TermStart = saved.TermStart
			if saved.TotalWeeks >= 1 && saved.TotalWeeks <= 30 {
				cfg.TotalWeeks = saved.TotalWeeks
			}
			cfg.UpdatedAt = saved.UpdatedAt
		}
	}
	cfg.CurrentWeek = calcWeekFromStart(cfg.TermStart, cfg.TotalWeeks)
	return cfg, nil
}

// GET /api/v1/config/calendar — public school-wide calendar config (no personal data)
func (s *AppServer) handleGetCalendar(c *gin.Context) {
	body := s.calendar.read(30*time.Second, func() []byte {
		ctx, cancel := context.WithTimeout(context.Background(), time.Second)
		defer cancel()
		cfg, err := s.loadCalendarConfig(ctx)
		if err != nil {
			return nil
		}
		data, _ := json.Marshal(gin.H{
			"ok": true, "term_name": cfg.TermName, "term_start": cfg.TermStart,
			"total_weeks": cfg.TotalWeeks, "current_week": cfg.CurrentWeek, "updated_at": cfg.UpdatedAt,
		})
		return data
	})
	if body == nil {
		c.JSON(503, gin.H{"ok": false, "error": "暂时无法同步校历，请使用本机课表"})
		return
	}
	c.Header("Cache-Control", "no-cache")
	c.Data(http.StatusOK, "application/json; charset=utf-8", body)
}

// POST /api/v1/admin/calendar — admin-controlled school-wide term start date
func (s *AppServer) handleAdminSetCalendar(c *gin.Context) {
	if !s.checkAdminSecret(c) {
		return
	}
	var req AdminSetCalendarReq
	if err := c.ShouldBindJSON(&req); err != nil {
		c.JSON(http.StatusBadRequest, gin.H{"ok": false, "error": "请填写合法的开学第一周周一日期（YYYY-MM-DD）"})
		return
	}
	startStr := strings.TrimSpace(req.TermStart)
	loc := shanghaiLocation()
	if _, err := time.ParseInLocation("2006-01-02", startStr, loc); err != nil {
		c.JSON(http.StatusBadRequest, gin.H{"ok": false, "error": "日期格式错误，应为 YYYY-MM-DD"})
		return
	}
	totalWeeks := req.TotalWeeks
	if totalWeeks < 1 || totalWeeks > 30 {
		totalWeeks = 20
	}
	termName := strings.TrimSpace(req.TermName)
	if termName == "" {
		termName = defaultCalendarConfig().TermName
	}
	cfg := SchoolCalendarConfig{
		TermName:    termName,
		TermStart:   startStr,
		TotalWeeks:  totalWeeks,
		CurrentWeek: calcWeekFromStart(startStr, totalWeeks),
		UpdatedAt:   time.Now().In(loc).Format("2006-01-02 15:04:05"),
	}
	raw, _ := json.Marshal(cfg)
	ctx, cancel := context.WithTimeout(c.Request.Context(), 3*time.Second)
	defer cancel()
	if err := s.rdb.Set(ctx, calendarConfigKey, raw, 0).Err(); err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"ok": false, "error": "写入 Redis 失败: " + err.Error()})
		return
	}
	s.calendar.mu.Lock()
	s.calendar.until = time.Time{}
	s.calendar.mu.Unlock()
	c.JSON(http.StatusOK, gin.H{
		"ok":       true,
		"message":  fmt.Sprintf("全校开学周已更新！当前自动推算为第 %d 周", cfg.CurrentWeek),
		"calendar": cfg,
	})
}
