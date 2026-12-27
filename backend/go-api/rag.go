package main

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"strings"
	"time"

	"github.com/gin-gonic/gin"
)

func (s *AppServer) checkAdminSecret(c *gin.Context) bool {
	expected := strings.TrimSpace(os.Getenv("ADMIN_SECRET"))
	if expected == "" {
		c.JSON(http.StatusServiceUnavailable, gin.H{"ok": false, "error": "ADMIN_SECRET not configured"})
		return false
	}
	got := strings.TrimSpace(c.GetHeader("X-Admin-Secret"))
	if got == "" {
		got = strings.TrimSpace(strings.TrimPrefix(c.GetHeader("Authorization"), "Bearer "))
	}
	if got != expected {
		c.JSON(http.StatusUnauthorized, gin.H{"ok": false, "error": "invalid ADMIN_SECRET"})
		return false
	}
	return true
}

func (s *AppServer) proxyToPyWorker(c *gin.Context, method, path string, body io.Reader, contentType string) {
	s.proxyToPyWorkerWithTimeout(c, method, path, body, contentType, 25*time.Second)
}

func (s *AppServer) proxyToPyWorkerWithTimeout(c *gin.Context, method, path string, body io.Reader, contentType string, timeout time.Duration) {
	ctx, cancel := context.WithTimeout(c.Request.Context(), timeout)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, method, s.pyWorker+path, body)
	if err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"ok": false, "error": err.Error()})
		return
	}
	if contentType != "" {
		req.Header.Set("Content-Type", contentType)
	}
	client := &http.Client{Timeout: timeout, Transport: s.httpClient.Transport}
	resp, err := client.Do(req)
	if err != nil {
		var tooLarge *http.MaxBytesError
		if errors.As(err, &tooLarge) {
			c.JSON(413, gin.H{"ok": false, "error": "请求过大，请拆分提交"})
			return
		}
		c.JSON(502, gin.H{"ok": false, "error": "题库服务暂不可用，请稍后重试"})
		return
	}
	defer resp.Body.Close()
	data, err := io.ReadAll(io.LimitReader(resp.Body, (4<<20)+1))
	if err != nil || len(data) > 4<<20 {
		c.JSON(502, gin.H{"ok": false, "error": "题库响应过大或不完整"})
		return
	}
	c.Data(resp.StatusCode, "application/json; charset=utf-8", data)
}

// POST /api/v1/rag/ask — Go rate limit + Redis exact cache -> Python pgvector RAG + Flywheel
func (s *AppServer) handleRagAsk(c *gin.Context) {
	ctx := c.Request.Context()
	rawBody, err := io.ReadAll(c.Request.Body)
	if err != nil || len(rawBody) == 0 {
		c.JSON(http.StatusBadRequest, gin.H{"ok": false, "error": "empty body"})
		return
	}

	// Exact request Redis cache (10 min TTL)
	sum := sha256.Sum256(rawBody)
	cacheKey := "mju:rag:ask:" + hex.EncodeToString(sum[:16])
	if cached, err := s.rdb.Get(ctx, cacheKey).Bytes(); err == nil && len(cached) > 0 {
		c.Header("X-Cache", "HIT")
		c.Data(http.StatusOK, "application/json; charset=utf-8", cached)
		return
	}

	// Keep cache hits usable behind campus NAT. Rate-limit misses per IP (30/min).
	rlKey := fmt.Sprintf("mju:rl:rag:%s:%d", c.ClientIP(), time.Now().Unix()/60)
	if cnt, err := s.rdb.Incr(ctx, rlKey).Result(); err == nil {
		if cnt == 1 {
			_ = s.rdb.Expire(ctx, rlKey, 65*time.Second).Err()
		}
		if cnt > 30 {
			c.JSON(http.StatusTooManyRequests, gin.H{"ok": false, "error": "请求过于频繁，请 1 分钟后再试"})
			return
		}
	}

	type reply struct {
		code int
		body []byte
	}
	value, err, _ := s.sf.Do(cacheKey, func() (any, error) {
		reqCtx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
		defer cancel()
		if data, e := s.rdb.Get(reqCtx, cacheKey).Bytes(); e == nil && len(data) > 0 {
			return reply{200, data}, nil
		}
		if !acquire(questionSlots) {
			return nil, errBusy
		}
		defer func() { <-questionSlots }()
		req, err := http.NewRequestWithContext(reqCtx, http.MethodPost, s.pyWorker+"/internal/rag/ask", bytes.NewReader(rawBody))
		if err != nil {
			return nil, err
		}
		req.Header.Set("Content-Type", "application/json")
		resp, err := s.httpClient.Do(req)
		if err != nil {
			return nil, err
		}
		defer resp.Body.Close()
		data, err := io.ReadAll(io.LimitReader(resp.Body, (2<<20)+1))
		if err != nil || len(data) > 2<<20 {
			return nil, fmt.Errorf("invalid worker response")
		}
		if resp.StatusCode == 200 {
			_ = s.rdb.Set(reqCtx, cacheKey, data, 10*time.Minute).Err()
		}
		return reply{resp.StatusCode, data}, nil
	})
	if err == errBusy {
		busy(c)
		return
	}
	if err != nil {
		c.JSON(502, gin.H{"ok": false, "error": "题库暂不可用，请稍后重试"})
		return
	}
	r := value.(reply)
	c.Header("X-Cache", "MISS")
	c.Data(r.code, "application/json; charset=utf-8", r.body)
}

// POST /api/v1/rag/contribute — Anonymized crowdsourced flywheel ingestion from App users
func (s *AppServer) handleRagContribute(c *gin.Context) {
	ctx := c.Request.Context()
	rlKey := fmt.Sprintf("mju:rl:contrib:%s:%d", c.ClientIP(), time.Now().Unix()/60)
	if cnt, err := s.rdb.Incr(ctx, rlKey).Result(); err == nil {
		if cnt == 1 {
			_ = s.rdb.Expire(ctx, rlKey, 65*time.Second).Err()
		}
		if cnt > 20 {
			c.JSON(http.StatusTooManyRequests, gin.H{"ok": false, "error": "rate limit"})
			return
		}
	}
	if !acquire(contributionSlots) {
		busy(c)
		return
	}
	defer func() { <-contributionSlots }()
	s.proxyToPyWorker(c, http.MethodPost, "/internal/rag/contribute", c.Request.Body, "application/json")
}

// POST /api/v1/rag/ingest — Admin batch JSON import
func (s *AppServer) handleRagIngest(c *gin.Context) {
	if !s.checkAdminSecret(c) {
		return
	}
	if !acquire(importSlots) {
		busy(c)
		return
	}
	defer func() { <-importSlots }()
	s.proxyToPyWorkerWithTimeout(c, http.MethodPost, "/internal/rag/ingest", c.Request.Body, "application/json", 90*time.Second)
}

// POST /api/v1/rag/ingest-file — Admin multipart PDF / DOCX / TXT / JSON file upload import
func (s *AppServer) handleRagIngestFile(c *gin.Context) {
	if !s.checkAdminSecret(c) {
		return
	}
	if !acquire(importSlots) {
		busy(c)
		return
	}
	defer func() { <-importSlots }()
	s.proxyToPyWorkerWithTimeout(c, http.MethodPost, "/internal/rag/ingest-file", c.Request.Body, c.GetHeader("Content-Type"), 90*time.Second)
}

// GET /api/v1/rag/stats — Public live stats of campus pgvector QA bank
func (s *AppServer) handleRagStats(c *gin.Context) {
	data := s.bankStats()
	if data == nil {
		c.JSON(502, gin.H{"ok": false, "error": "题库统计暂不可用"})
		return
	}
	c.Data(200, "application/json; charset=utf-8", data)
}
