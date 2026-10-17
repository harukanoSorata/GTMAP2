package httpapi

import (
	"strconv"
	"time"

	"github.com/gin-gonic/gin"

	"gtserver/internal/store"
)

type adminUserView struct {
	ID                string     `json:"id"`
	Username          string     `json:"username"`
	Phone             string     `json:"phone"`
	Status            string     `json:"status"`
	RegisteredAt      time.Time  `json:"registeredAt"`
	LastLoginAt       *time.Time `json:"lastLoginAt,omitempty"`
	OwnedDeviceCount  int        `json:"ownedDeviceCount,omitempty"`
	SharedDeviceCount int        `json:"sharedDeviceCount,omitempty"`
}

func adminUserFrom(u store.AppUser) adminUserView {
	return adminUserView{ID: u.ID, Username: u.Username, Phone: u.Phone, Status: u.Status, RegisteredAt: u.RegisteredAt, LastLoginAt: u.LastLoginAt}
}

func adminRowFrom(r store.ListUsersRow) adminUserView {
	v := adminUserFrom(r.AppUser)
	v.OwnedDeviceCount = r.OwnedDeviceCount
	v.SharedDeviceCount = r.SharedDeviceCount
	return v
}

type adminLoginRequest struct {
	Username string `json:"username"`
	Password string `json:"password"`
}

func (s *Server) adminLogin(c *gin.Context) {
	var req adminLoginRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	admin, token, err := s.admin.Login(c.Request.Context(), req.Username, req.Password)
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"token": token, "admin": gin.H{"id": admin.ID, "username": admin.Username, "role": admin.Role}})
}

type adminCreateUserRequest struct {
	Username string `json:"username"`
	Phone    string `json:"phone"`
	Password string `json:"password"`
}

func (s *Server) adminUsers(c *gin.Context) {
	search := c.Query("search")
	limit, _ := strconv.Atoi(c.DefaultQuery("limit", "50"))
	offset, _ := strconv.Atoi(c.DefaultQuery("offset", "0"))
	rows, total, err := s.admin.ListUsers(c.Request.Context(), search, limit, offset)
	if err != nil {
		fail(c, err)
		return
	}
	out := make([]adminUserView, 0, len(rows))
	for _, r := range rows {
		out = append(out, adminRowFrom(r))
	}
	ok(c, gin.H{"total": total, "items": out})
}

func (s *Server) adminCreateUser(c *gin.Context) {
	var req adminCreateUserRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	user, err := s.admin.CreateUser(c.Request.Context(), currentAdmin(c).ID, req.Username, req.Phone, req.Password)
	if err != nil {
		fail(c, err)
		return
	}
	okCreated(c, adminUserFrom(user))
}

func (s *Server) adminUserGet(c *gin.Context) {
	user, err := s.store.FindUserByID(c.Request.Context(), c.Param("id"))
	if err == store.ErrNotFound {
		failMessage(c, 404, "USER_NOT_FOUND", "用户不存在")
		return
	}
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, adminUserFrom(user))
}

type adminUserDevicesView struct {
	Tboxes          []store.DeviceView `json:"tboxes"`
	VirtualVehicles []store.DeviceView `json:"virtualVehicles"`
	BikeLocks       []store.DeviceView `json:"bikeLocks"`
	Instruments     []store.DeviceView `json:"instruments"`
}

func (s *Server) adminUserDevices(c *gin.Context) {
	views, err := s.device.List(c.Request.Context(), c.Param("id"))
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, adminUserDevicesView{
		Tboxes:          views,
		VirtualVehicles: []store.DeviceView{},
		BikeLocks:       []store.DeviceView{},
		Instruments:     []store.DeviceView{},
	})
}

type adminResetPasswordRequest struct {
	Password string `json:"password"`
}

func (s *Server) adminUserResetPassword(c *gin.Context) {
	var req adminResetPasswordRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	if err := s.admin.ResetPassword(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), req.Password); err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"reset": true})
}

func (s *Server) adminUserEnable(c *gin.Context) {
	if _, err := s.admin.UpdateUserStatus(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), "active"); err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"enabled": true})
}

func (s *Server) adminUserDisable(c *gin.Context) {
	if _, err := s.admin.UpdateUserStatus(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), "disabled"); err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"disabled": true})
}

func (s *Server) adminUserDelete(c *gin.Context) {
	if err := s.admin.DeleteUser(c.Request.Context(), currentAdmin(c).ID, c.Param("id")); err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"deleted": true})
}

func (s *Server) adminDevices(c *gin.Context) {
	search := c.Query("search")
	bindingStatus := c.Query("bindingStatus")
	limit, _ := strconv.Atoi(c.DefaultQuery("limit", "50"))
	offset, _ := strconv.Atoi(c.DefaultQuery("offset", "0"))
	devices, total, err := s.admin.ListDevices(c.Request.Context(), search, bindingStatus, limit, offset)
	if err != nil {
		fail(c, err)
		return
	}
	out := make([]store.DeviceView, 0, len(devices))
	for _, d := range devices {
		out = append(out, d.View("", ""))
	}
	ok(c, gin.H{"total": total, "items": out})
}

type adminCreateDeviceRequest struct {
	ModuleSN     string `json:"moduleSn"`
	ProductModel string `json:"productModel"`
	DisplayName  string `json:"displayName"`
}

func (s *Server) adminCreateDevice(c *gin.Context) {
	var req adminCreateDeviceRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	d, err := s.admin.CreateDevice(c.Request.Context(), currentAdmin(c).ID, req.ModuleSN, req.ProductModel, req.DisplayName)
	if err != nil {
		fail(c, err)
		return
	}
	okCreated(c, d.View("", ""))
}

type bindingUserView struct {
	BindingID string `json:"bindingId"`
	UserID    string `json:"userId"`
	Username  string `json:"username"`
	Phone     string `json:"phone"`
	Role      string `json:"role"`
	Permission string `json:"permission"`
}

func (s *Server) adminDeviceDetail(c *gin.Context) {
	d, bindings, err := s.admin.DeviceDetail(c.Request.Context(), c.Param("id"))
	if err != nil {
		fail(c, err)
		return
	}
	bs := make([]bindingUserView, 0, len(bindings))
	for _, b := range bindings {
		bs = append(bs, bindingUserView{BindingID: b.ID, UserID: b.UserID, Username: b.Username, Phone: b.Phone, Role: b.Role, Permission: b.Permission})
	}
	ok(c, gin.H{"device": d.View("", ""), "bindings": bs})
}

func (s *Server) adminDeviceIdentityFull(c *gin.Context) {
	iccid, err := s.admin.IdentityFull(c.Request.Context(), c.Param("id"))
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"simIccidFull": iccid})
}

type adminLifecycleRequest struct {
	Status string `json:"status"`
	Remark string `json:"remark"`
}

func (s *Server) adminDeviceLifecycle(c *gin.Context) {
	var req adminLifecycleRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	if err := s.admin.Lifecycle(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), req.Status, req.Remark); err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"updated": true})
}

type adminBindRequest struct {
	UserID string `json:"userId"`
	Phone  string `json:"phone"`
	Role   string `json:"role"`
	Source string `json:"source"`
}

func (s *Server) resolveBindUser(c *gin.Context, req adminBindRequest) (string, bool) {
	if req.Phone != "" {
		u, err := s.store.FindUserByPhone(c.Request.Context(), req.Phone)
		if err == store.ErrNotFound {
			failMessage(c, 404, "USER_NOT_FOUND", "该手机号用户不存在")
			return "", false
		}
		if err != nil {
			failMessage(c, 500, "INTERNAL", "查询用户失败")
			return "", false
		}
		return u.ID, true
	}
	if req.UserID == "" {
		failMessage(c, 400, "INVALID_PARAMS", "请填写用户手机号")
		return "", false
	}
	return req.UserID, true
}

func (s *Server) adminDeviceBind(c *gin.Context) {
	var req adminBindRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	userID, okc := s.resolveBindUser(c, req)
	if !okc {
		return
	}
	role := req.Role
	if role == "" {
		role = "owner"
	}
	source := req.Source
	if source == "" {
		source = "admin"
	}
	if err := s.admin.Bind(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), userID, role, source); err != nil {
		fail(c, err)
		return
	}
	okCreated(c, gin.H{"bound": true})
}

func (s *Server) adminDeviceShare(c *gin.Context) {
	var req adminBindRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	userID, okc := s.resolveBindUser(c, req)
	if !okc {
		return
	}
	if err := s.admin.Bind(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), userID, "shared", "admin"); err != nil {
		fail(c, err)
		return
	}
	okCreated(c, gin.H{"shared": true})
}

func (s *Server) adminDeviceUnbind(c *gin.Context) {
	if err := s.admin.Unbind(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), c.Param("userId")); err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"unbound": true})
}

func (s *Server) adminDeviceCommand(c *gin.Context) {
	var req commandRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	view, err := s.admin.SendCommand(c.Request.Context(), currentAdmin(c).ID, c.Param("id"), req.Method, req.Params)
	if err != nil {
		fail(c, err)
		return
	}
	okCreated(c, view)
}

type adminSettingsRequest struct {
	LocationIntervalSeconds  int64 `json:"locationIntervalSeconds"`
	HeartbeatIntervalSeconds int64 `json:"heartbeatIntervalSeconds"`
	CommandAckTimeoutSeconds int64 `json:"commandAckTimeoutSeconds"`
	ShareLimit               int64 `json:"shareLimit"`
}

func (s *Server) adminSettings(c *gin.Context) {
	g, err := s.admin.GetSettings(c.Request.Context())
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{
		"locationIntervalSeconds":  g.LocationIntervalSeconds,
		"heartbeatIntervalSeconds": g.HeartbeatIntervalSeconds,
		"commandAckTimeoutSeconds": g.CommandAckTimeoutSeconds,
		"shareLimit":               g.ShareLimit,
		"revision":                 g.Revision,
	})
}

func (s *Server) adminUpdateSettings(c *gin.Context) {
	var req adminSettingsRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	g, err := s.admin.UpdateSettings(c.Request.Context(), currentAdmin(c).ID, req.LocationIntervalSeconds, req.HeartbeatIntervalSeconds, req.CommandAckTimeoutSeconds, req.ShareLimit)
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"revision": g.Revision})
}

func (s *Server) adminLogs(c *gin.Context) {
	limit, _ := strconv.Atoi(c.DefaultQuery("limit", "50"))
	offset, _ := strconv.Atoi(c.DefaultQuery("offset", "0"))
	rows, total, err := s.admin.ListLogs(c.Request.Context(), store.AuditFilter{
		UserID: c.Query("userId"), DeviceID: c.Query("deviceId"), Action: c.Query("action"), Limit: limit, Offset: offset,
	})
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, gin.H{"total": total, "items": rows})
}

