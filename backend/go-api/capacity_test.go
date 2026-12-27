package main

import (
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/alicebob/miniredis/v2"
	"github.com/gin-gonic/gin"
	"github.com/redis/go-redis/v9"
)

type mockTransport func(*http.Request) string

func (f mockTransport) RoundTrip(r *http.Request) (*http.Response, error) {
	return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader(f(r))), Header: make(http.Header)}, nil
}

func fixture(t *testing.T, transport mockTransport) (*gin.Engine, *miniredis.Miniredis) {
	t.Helper()
	gin.SetMode(gin.TestMode)
	m := miniredis.RunT(t)
	rdb := redis.NewClient(&redis.Options{Addr: m.Addr(), PoolSize: 12})
	t.Cleanup(func() { rdb.Close() })
	s := &AppServer{rdb: rdb, pyWorker: "http://test.invalid", httpClient: &http.Client{Transport: transport}}
	r := gin.New()
	r.Use(guardRequests)
	r.GET("/summary", s.handleOverview)
	r.GET("/stats", s.handleRagStats)
	r.GET("/calendar", s.handleGetCalendar)
	r.POST("/calendar", s.handleAdminSetCalendar)
	r.GET("/washer", s.handleWasherStatus)
	r.GET("/elec", s.handleElecQuery)
	r.POST("/ask", s.handleRagAsk)
	r.GET("/charger", s.handleChargerStatus)
	r.POST("/api/v1/rag/ingest", s.handleRagIngest)
	return r, m
}

func runRequest(r http.Handler, url, payload string) *httptest.ResponseRecorder {
	method := "GET"
	if payload != "" {
		method = "POST"
	}
	w := httptest.NewRecorder()
	req := httptest.NewRequest(method, url, strings.NewReader(payload))
	req.Header.Set("X-Admin-Secret", "test-secret")
	r.ServeHTTP(w, req)
	return w
}

func parallelChecks(t *testing.T, n int, fn func()) {
	t.Helper()
	var wg sync.WaitGroup
	jobs := make(chan struct{}, 32)
	for i := 0; i < n; i++ {
		jobs <- struct{}{}
		wg.Add(1)
		go func() { defer wg.Done(); defer func() { <-jobs }(); fn() }()
	}
	wg.Wait()
}

func TestPublicBurst(t *testing.T) {
	var calls atomic.Int32
	r, m := fixture(t, func(req *http.Request) string {
		if req.URL.Path != "/internal/rag/stats" {
			t.Error("unexpected upstream")
		}
		calls.Add(1)
		return `{"ok":true,"total_questions":618,"courses":["hidden"]}`
	})
	m.Set(chargerCacheKey, `{"ok":true,"summary":{"freePorts":12},"devices":[{"address":"hidden"}]}`)
	m.Set(dlTotalKey, "123")
	parallelChecks(t, 1000, func() {
		w := runRequest(r, "/summary", "")
		body := w.Body.String()
		if w.Code != 200 || strings.Contains(body, "hidden") || !strings.Contains(body, `"total_downloads":123`) || !strings.Contains(body, `"total_questions":618`) || !strings.Contains(body, `"freePorts":12`) {
			t.Errorf("bad summary %s", body)
		}
		if runRequest(r, "/calendar", "").Code != 200 {
			t.Error("calendar")
		}
	})
	if calls.Load() != 1 {
		t.Fatal(calls.Load())
	}
	t.Setenv("ADMIN_SECRET", "test-secret")
	if w := runRequest(r, "/calendar", `{"term_start":"2026-09-07","term_name":"test-term"}`); w.Code != 200 {
		t.Fatal(w.Body.String())
	}
	if !strings.Contains(runRequest(r, "/calendar", "").Body.String(), "test-term") {
		t.Fatal("stale calendar after edit")
	}
}

func TestElectricityBurst(t *testing.T) {
	var balance, days atomic.Int32
	r, _ := fixture(t, func(req *http.Request) string {
		time.Sleep(10 * time.Millisecond)
		if req.URL.String() == whqDaysURL {
			days.Add(1)
			return `{"code":0,"list":[{"elecdate":"2026-12-24","useelec":"3.2"}]}`
		}
		balance.Add(1)
		return `{"success":true,"elec":"剩余42度"}`
	})
	const dorm = "/elec?area_id=1&building_id=2&room_id=3&refresh=1"
	parallelChecks(t, 1000, func() {
		w := runRequest(r, dorm+"&days=0", "")
		if w.Code != 200 || !strings.Contains(w.Body.String(), `"balance":42`) {
			t.Error("balance")
		}
	})
	if days.Load() != 0 {
		t.Fatal("unrequested history")
	}
	for i := 0; i < 2; i++ {
		if !strings.Contains(runRequest(r, dorm+"&days=1", "").Body.String(), `"kwh":3.2`) {
			t.Error("history")
		}
	}
	if balance.Load() != 1 || days.Load() != 1 {
		t.Fatal(balance.Load(), days.Load())
	}
}

func TestQuestionAndWasherDedup(t *testing.T) {
	var ask, machines atomic.Int32
	r, m := fixture(t, func(req *http.Request) string {
		if req.URL.Path == "/internal/rag/ask" {
			ask.Add(1)
			time.Sleep(25 * time.Millisecond)
			return `{"ok":true}`
		}
		machines.Add(1)
		return `{"MachineStatus":1}`
	})
	m.Set(leshuangTokenKey, "mock")
	parallelChecks(t, 20, func() {
		if runRequest(r, "/ask", `{"question":"test"}`).Code != 200 {
			t.Error("ask")
		}
	})
	for i := 0; i < 40; i++ {
		w := runRequest(r, "/ask", `{"question":"test"}`)
		if w.Code != 200 || w.Header().Get("X-Cache") != "HIT" {
			t.Fatal("cached questions blocked by shared NAT limit")
		}
	}
	for _, url := range []string{"/washer?sns=2,1,1", "/washer?sns=1,2&refresh=1"} {
		if runRequest(r, url, "").Code != 200 {
			t.Error("washer")
		}
	}
	if ask.Load() != 1 || machines.Load() != 2 {
		t.Fatal(ask.Load(), machines.Load())
	}
}

func TestSaturationAndBodyLimit(t *testing.T) {
	r, _ := fixture(t, func(req *http.Request) string { t.Error("unexpected upstream"); return "{}" })
	for i := 0; i < cap(elecSlots); i++ {
		elecSlots <- struct{}{}
		defer func() { <-elecSlots }()
	}
	w := runRequest(r, "/elec?area_id=1&building_id=2&room_id=4", "")
	if w.Code != 503 || w.Header().Get("Retry-After") == "" {
		t.Fatal(w.Code)
	}
	if runRequest(r, "/calendar", "").Code != 200 {
		t.Fatal("unrelated request blocked")
	}
	if runRequest(r, "/ask", strings.Repeat("x", 65537)).Code != 413 {
		t.Fatal("oversized input accepted")
	}
	t.Setenv("ADMIN_SECRET", "test-secret")
	importSlots <- struct{}{}
	defer func() { <-importSlots }()
	if runRequest(r, "/api/v1/rag/ingest", "{}").Code != 503 {
		t.Fatal("duplicate import allowed")
	}
}

func TestDistinctDormLoad(t *testing.T) {
	var active, peak, success, busyCount atomic.Int32
	r, _ := fixture(t, func(req *http.Request) string {
		n := active.Add(1)
		for p := peak.Load(); n > p && !peak.CompareAndSwap(p, n); p = peak.Load() {
		}
		time.Sleep(40 * time.Millisecond)
		active.Add(-1)
		return `{"success":true,"elec":"42"}`
	})
	var id atomic.Int32
	parallelChecks(t, 32, func() {
		url := fmt.Sprintf("/elec?area_id=1&building_id=2&room_id=%d&days=0", id.Add(1))
		switch runRequest(r, url, "").Code {
		case 200:
			success.Add(1)
		case 503:
			busyCount.Add(1)
		default:
			t.Error("unexpected status")
		}
	})
	if peak.Load() > int32(cap(elecSlots)) || success.Load() == 0 {
		t.Fatal(peak.Load())
	}
	t.Logf("32 cold distinct rooms, success=%d retry=%d upstream peak=%d", success.Load(), busyCount.Load(), peak.Load())
}

func TestMetricsWindow(t *testing.T) {
	m := routeMetrics{buckets: make(map[string]*[5]minuteCounts)}
	now := time.Unix(1770000000, 0)
	for i := 0; i < 19; i++ {
		m.record("/api/test", 200, 27*time.Millisecond, now)
	}
	m.record("/api/test", 503, 4*time.Second, now)
	rows := m.report(now)
	if len(rows) != 1 || rows[0].Errors != 1 || rows[0].P95 != 50 {
		t.Fatal(rows)
	}
	if len(m.report(now.Add(5*time.Minute))) != 0 {
		t.Fatal("stale counters")
	}
}

func TestWarmupStats(t *testing.T) {
	var calls atomic.Int32
	r, _ := fixture(t, func(*http.Request) string {
		if calls.Add(1) == 1 {
			return `{"ok":false,"total_questions":0}`
		}
		return `{"ok":true,"total_questions":618}`
	})
	w := runRequest(r, "/summary", "")
	if w.Header().Get("Cache-Control") != "no-store" || strings.Contains(w.Body.String(), `"bank":`) {
		t.Fatal("partial summary cached publicly")
	}
	runRequest(r, "/stats", "")
	if calls.Load() != 1 {
		t.Fatal("startup reads not coalesced")
	}
	time.Sleep(1100 * time.Millisecond)
	w = runRequest(r, "/summary", "")
	if !strings.Contains(w.Body.String(), `"total_questions":618`) || calls.Load() != 2 {
		t.Fatal("still serving incomplete data", w.Body.String())
	}
	if w.Header().Get("Cache-Control") != "public, max-age=30" {
		t.Fatal("ready summary not cached")
	}
}
