package main

import (
	"sort"
	"sync"
	"time"
)

// Five one-minute buckets per known Gin route. No query strings or user identifiers.
var durations = [...]int64{10, 25, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 30000, 60000, 120000}

type minuteCounts struct {
	Minute                 int64
	Total, Errors, Limited int
	Latency                [len(durations) + 1]int
}
type routeReport struct {
	Route    string `json:"route"`
	Requests int    `json:"requests"`
	Errors   int    `json:"errors_5xx"`
	Limited  int    `json:"limited_429"`
	P95      int64  `json:"p95_upper_ms"`
}
type routeMetrics struct {
	mu      sync.Mutex
	buckets map[string]*[5]minuteCounts
}

var traffic = routeMetrics{buckets: make(map[string]*[5]minuteCounts)}

func (m *routeMetrics) record(path string, status int, elapsed time.Duration, now time.Time) {
	if path == "" || path == "/api/v1/admin/overview" {
		return
	}
	minute := now.Unix() / 60
	index := sort.Search(len(durations), func(i int) bool { return elapsed <= time.Duration(durations[i])*time.Millisecond })
	m.mu.Lock()
	defer m.mu.Unlock()
	series := m.buckets[path]
	if series == nil {
		series = new([5]minuteCounts)
		m.buckets[path] = series
	}
	b := &series[minute%5]
	if b.Minute != minute {
		*b = minuteCounts{Minute: minute}
	}
	b.Total++
	if status >= 500 {
		b.Errors++
	}
	if status == 429 {
		b.Limited++
	}
	b.Latency[index]++
}

func (m *routeMetrics) report(now time.Time) []routeReport {
	minute := now.Unix() / 60
	m.mu.Lock()
	defer m.mu.Unlock()
	reports := make([]routeReport, 0, len(m.buckets))
	for route, series := range m.buckets {
		row := routeReport{Route: route, P95: -1}
		var histogram [len(durations) + 1]int
		for _, b := range series {
			if b.Minute <= minute-5 || b.Minute > minute {
				continue
			}
			row.Requests += b.Total
			row.Errors += b.Errors
			row.Limited += b.Limited
			for i, n := range b.Latency {
				histogram[i] += n
			}
		}
		if row.Requests == 0 {
			continue
		}
		sum := 0
		for i, ms := range durations {
			sum += histogram[i]
			if sum*100 >= 95*row.Requests {
				row.P95 = ms
				break
			}
		}
		reports = append(reports, row)
	}
	sort.Slice(reports, func(i, j int) bool { return reports[i].Requests > reports[j].Requests })
	return reports
}
