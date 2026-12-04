package main

import (
	"context"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strconv"
	"syscall"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/api"
	"github.com/oforomar/radiorecorder/server/internal/recorder"
	"github.com/oforomar/radiorecorder/server/internal/schedule"
	"github.com/oforomar/radiorecorder/server/internal/store"
)

func main() {
	listenAddr := envOr("LISTEN_ADDR", "127.0.0.1:8080")
	dataDir := envOr("DATA_DIR", "/var/lib/radiorecorder")
	streamURL := envOr("STREAM_URL", recorder.DefaultStreamURL)
	scheduleURL := envOr("SCHEDULE_URL", schedule.DefaultAPIURL)
	apiToken := os.Getenv("API_TOKEN")
	retentionDays := envIntOr("RETENTION_DAYS", recorder.DefaultRetentionDays)

	if apiToken == "" {
		log.Printf("WARNING: API_TOKEN is empty; /api/* endpoints are unauthenticated")
	}

	dbPath := filepath.Join(dataDir, "radiorecorder.db")
	segDir := filepath.Join(dataDir, "segments")

	st, err := store.Open(dbPath)
	if err != nil {
		log.Fatalf("open sqlite store: %v", err)
	}
	defer st.Close()

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	rec := recorder.New(streamURL, segDir, st, retentionDays)
	go rec.Run(ctx)

	syncer := schedule.NewSyncer(st, scheduleURL)
	go syncer.RunLoop(ctx)

	apiSrv := api.New(st, rec, segDir, apiToken)
	httpSrv := &http.Server{
		Addr:              listenAddr,
		Handler:           apiSrv.Handler(),
		ReadHeaderTimeout: 10 * time.Second,
	}

	go func() {
		log.Printf("radiorecorder server listening on %s (dataDir=%s retention=%dd)", listenAddr, dataDir, retentionDays)
		if err := httpSrv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			log.Fatalf("http server failed: %v", err)
		}
	}()

	<-ctx.Done()
	log.Printf("shutting down radiorecorder server...")
	shutCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	_ = httpSrv.Shutdown(shutCtx)
}

func envOr(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}

func envIntOr(key string, fallback int) int {
	if v := os.Getenv(key); v != "" {
		if n, err := strconv.Atoi(v); err == nil && n > 0 {
			return n
		}
	}
	return fallback
}
