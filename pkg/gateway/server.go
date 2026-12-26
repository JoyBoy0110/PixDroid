package gateway

import (
	"context"
	"fmt"
	"net/http"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/events"
	"github.com/JoyBoy0110/pixdroid/pkg/routines"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/logger"
)

// Server is the Gateway HTTP server that exposes the Config API.
type Server struct {
	cfg        *config.Config
	configPath string
	server     *http.Server
	onRestart  func()
	translator func(ctx context.Context, text, from, to string) (string, error)
	routines   *routines.Store
	models     ModelController
	extractor  func(ctx context.Context, text, image string, now time.Time) (events.Event, error)
}

// NewServer creates a new Gateway HTTP server.
func NewServer(cfg *config.Config, configPath string, onRestart func()) *Server {
	return &Server{
		cfg:        cfg,
		configPath: configPath,
		onRestart:  onRestart,
	}
}

// SetTranslator installs the function behind POST /api/translate (needs a working LLM provider).
func (s *Server) SetTranslator(fn func(ctx context.Context, text, from, to string) (string, error)) {
	s.translator = fn
}

// SetEventExtractor installs the function behind POST /api/events/extract.
func (s *Server) SetEventExtractor(fn func(ctx context.Context, text, image string, now time.Time) (events.Event, error)) {
	s.extractor = fn
}

// SetRoutines gives the gateway the routines store behind GET/PUT /api/routines.
func (s *Server) SetRoutines(r *routines.Store) { s.routines = r }

// Start begins listening for HTTP requests on the configured host:port.
func (s *Server) Start() error {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/config/schema", s.authMiddleware(s.handleGetSchema))
	mux.HandleFunc("GET /api/config", s.authMiddleware(s.handleGetConfig))
	mux.HandleFunc("PUT /api/config", s.authMiddleware(s.handlePutConfig))
	mux.HandleFunc("GET /api/debug/log", s.authMiddleware(s.handleDebugLog))
	mux.HandleFunc("GET /api/debug/tools", s.authMiddleware(s.handleDebugTools))
	mux.HandleFunc("POST /api/debug/clear", s.authMiddleware(s.handleDebugClear))
	mux.HandleFunc("POST /api/events/extract", s.authMiddleware(s.handleExtractEvent))
	mux.HandleFunc("POST /api/mail/scan", s.authMiddleware(s.handleMailScan))
	mux.HandleFunc("GET /api/models", s.authMiddleware(s.handleGetModels))
	mux.HandleFunc("PUT /api/models", s.authMiddleware(s.handlePutModels))
	mux.HandleFunc("POST /api/models/activate", s.authMiddleware(s.handleActivateModel))
	mux.HandleFunc("POST /api/models/export", s.authMiddleware(s.handleExportModels))
	mux.HandleFunc("POST /api/models/import", s.authMiddleware(s.handleImportModels))
	mux.HandleFunc("GET /api/vision-models", s.authMiddleware(s.handleGetVisionModels))
	mux.HandleFunc("PUT /api/vision-models", s.authMiddleware(s.handlePutVisionModels))
	mux.HandleFunc("POST /api/vision-models/activate", s.authMiddleware(s.handleActivateVisionModel))
	mux.HandleFunc("POST /api/vision-models/test", s.authMiddleware(s.handleTestVisionModel))
	mux.HandleFunc("GET /api/email", s.authMiddleware(s.handleGetEmail))
	mux.HandleFunc("PUT /api/email", s.authMiddleware(s.handlePutEmail))
	mux.HandleFunc("POST /api/email/test", s.authMiddleware(s.handleTestEmail))
	mux.HandleFunc("GET /api/routines", s.authMiddleware(s.handleGetRoutines))
	mux.HandleFunc("PUT /api/routines", s.authMiddleware(s.handlePutRoutines))
	mux.HandleFunc("POST /api/translate", s.authMiddleware(s.handleTranslate))
	mux.HandleFunc("POST /api/setup/init", s.handleSetupInit)
	mux.HandleFunc("PUT /api/setup/complete", s.authMiddleware(s.handleSetupComplete))

	addr := fmt.Sprintf("127.0.0.1:%d", s.cfg.Gateway.Port)
	s.server = &http.Server{
		Addr:    addr,
		Handler: mux,
	}

	go func() {
		logger.InfoCF("gateway", "HTTP server starting", map[string]interface{}{"addr": addr})
		if err := s.server.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			logger.ErrorCF("gateway", "HTTP server error", map[string]interface{}{"error": err.Error()})
		}
	}()

	return nil
}

// Stop gracefully shuts down the HTTP server.
func (s *Server) Stop(ctx context.Context) error {
	if s.server == nil {
		return nil
	}
	return s.server.Shutdown(ctx)
}
