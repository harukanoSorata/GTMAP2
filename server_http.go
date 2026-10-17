package httpapi

import (
	"net/http"
	"context"
	"time"

	"github.com/gin-gonic/gin"

	"gtserver/internal/account"
	"gtserver/internal/admin"
	"gtserver/internal/command"
	"gtserver/internal/config"
	"gtserver/internal/device"
	"gtserver/internal/presence"
	"gtserver/internal/store"
	"gtserver/internal/telemetry"
)

type Server struct {
	cfg       config.Config
	store     *store.Store
	account   *account.Service
	device    *device.Service
	commands  *command.Service
	telemetry *telemetry.Service
	presence  *presence.Service
	admin     *admin.Service
	engine    *gin.Engine
}

func New(cfg config.Config, st *store.Store, accountSvc *account.Service, deviceSvc *device.Service, commandSvc *command.Service, telemetrySvc *telemetry.Service, presenceSvc *presence.Service, adminSvc *admin.Service) *Server {
	s := &Server{
		cfg: cfg, store: st, account: accountSvc, device: deviceSvc,
		commands: commandSvc, telemetry: telemetrySvc, presence: presenceSvc, admin: adminSvc,
	}

	gin.SetMode(gin.ReleaseMode)
	r := gin.New()
	r.Use(gin.Recovery())

	r.GET("/api/gt/health", s.health)
	r.GET("/health", s.health)

	// Device bootstrap (no app token, requires bootstrap secret).
	bootstrap := r.Group("/api/gt/device")
	bootstrap.Use(s.bootstrapSecret)
	bootstrap.POST("/bootstrap", s.deviceBootstrap)

	// App API.
	app := r.Group("/api/gt/app")
	{
		app.POST("/auth/register", s.appRegister)
		app.POST("/auth/login", s.appLogin)

		authd := app.Group("")
		authd.Use(s.appAuth)
		{
			authd.GET("/me", s.appMe)
			authd.POST("/bindings/scan", s.appBind)
			authd.POST("/tbox/bind", s.appBind)
			authd.DELETE("/tbox/:id/binding", s.appUnbind)
			authd.GET("/devices", s.appDevices)
			authd.GET("/devices/:id/detail", s.appDeviceDetail)
			authd.GET("/devices/:id/logs", s.appDeviceLogs)
			authd.POST("/devices/:id/commands", s.appCommand)
			authd.GET("/commands/:id", s.appCommandStatus)
			authd.POST("/vehicles/sync", s.appVehiclesSync)
			authd.GET("/vehicles", s.appVehiclesList)
			authd.POST("/vehicles", s.appVehicleCreate)
			authd.POST("/vehicles/:id/modules", s.appVehicleAttachModule)
			authd.DELETE("/vehicles/:id/modules/:moduleId", s.appVehicleDetachModule)
			authd.DELETE("/vehicles/:id", s.appVehicleDelete)
			authd.POST("/vehicles/:id/commands", s.appVehicleCommand)
		}
	}

	// Admin API.
	adm := r.Group("/api/gt/admin")
	adm.POST("/auth/login", s.adminLogin)
	{
		authd := adm.Group("")
		authd.Use(s.adminAuth)
		{
			authd.GET("/users", s.adminUsers)
			authd.POST("/users", s.adminCreateUser)
			authd.GET("/users/:id", s.adminUserGet)
			authd.GET("/users/:id/devices", s.adminUserDevices)
			authd.POST("/users/:id/reset-password", s.adminUserResetPassword)
			authd.POST("/users/:id/enable", s.adminUserEnable)
			authd.POST("/users/:id/disable", s.adminUserDisable)
			authd.DELETE("/users/:id", s.adminUserDelete)

			authd.GET("/devices", s.adminDevices)
			authd.POST("/devices", s.adminCreateDevice)
			authd.GET("/devices/:id", s.adminDeviceDetail)
			authd.POST("/devices/:id/identity/full", s.adminDeviceIdentityFull)
			authd.POST("/devices/:id/lifecycle", s.adminDeviceLifecycle)
			authd.POST("/devices/:id/bind", s.adminDeviceBind)
			authd.POST("/devices/:id/share", s.adminDeviceShare)
			authd.DELETE("/devices/:id/bindings/:userId", s.adminDeviceUnbind)
			authd.POST("/devices/:id/commands", s.adminDeviceCommand)

			authd.GET("/settings/global", s.adminSettings)
			authd.POST("/settings/global", s.adminUpdateSettings)
			authd.GET("/operation-logs", s.adminLogs)
		}
	}

	// EMQX integration hooks (no user auth; secured by network / secret below).
	emqx := r.Group("/mqtt")
	emqx.POST("/auth", s.emqxAuth)
	emqx.POST("/acl", s.emqxACL)
	emqx.POST("/events", s.emqxEvents)
	emqx.POST("/ingest", s.emqxIngest)

	s.engine = r
	return s
}

func (s *Server) Handler() http.Handler { return s.engine }

// StartWorkers launches background loops (command timeout sweeper).
func (s *Server) StartWorkers(ctx context.Context) {
	go func() {
		ticker := time.NewTicker(5 * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-ticker.C:
				_, _ = s.commands.TimeoutOnce(ctx)
			}
		}
	}()
}
