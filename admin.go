package admin

import (
	"crypto/rand"
	"encoding/hex"
	"strings"
	"context"
	"encoding/json"
	"regexp"
	"time"

	"gtserver/internal/auth"
	"gtserver/internal/command"
	"gtserver/internal/errs"
	"gtserver/internal/store"
	"github.com/google/uuid"
)

var phoneRe = regexp.MustCompile(`^1[3-9]\d{9}$`)

type Service struct {
	store    *store.Store
	commands *command.Service
	secret   string
	adminTTL time.Duration
}

func New(s *store.Store, commands *command.Service, secret string, adminTTL time.Duration) *Service {
	return &Service{store: s, commands: commands, secret: secret, adminTTL: adminTTL}
}

func (s *Service) EnsureBootstrap(ctx context.Context, username, password string) error {
	n, err := s.store.CountAdmins(ctx)
	if err != nil {
		return err
	}
	if n > 0 {
		return nil
	}
	hash, err := auth.HashPassword(password)
	if err != nil {
		return err
	}
	_, err = s.store.CreateAdmin(ctx, username, hash, "admin")
	return err
}

func (s *Service) Login(ctx context.Context, username, password string) (store.AdminUser, string, error) {
	admin, err := s.store.FindAdminByUsername(ctx, username)
	if err == store.ErrNotFound {
		return store.AdminUser{}, "", errs.Unauthorized("INVALID_CREDENTIALS", "管理员账号或密码错误")
	}
	if err != nil {
		return store.AdminUser{}, "", errs.Internal("登录失败")
	}
	if !auth.VerifyPassword(password, admin.PasswordHash) {
		return store.AdminUser{}, "", errs.Unauthorized("INVALID_CREDENTIALS", "管理员账号或密码错误")
	}
	token, err := auth.IssueAdminToken(s.secret, admin.ID, s.adminTTL, admin.TokenVersion)
	if err != nil {
		return store.AdminUser{}, "", errs.Internal("签发凭证失败")
	}
	return admin, token, nil
}

func (s *Service) ListUsers(ctx context.Context, search string, limit, offset int) ([]store.ListUsersRow, int, error) {
	rows, total, err := s.store.ListUsers(ctx, store.ListUsersFilter{Search: search, Limit: limit, Offset: offset})
	if err != nil {
		return nil, 0, errs.Internal("查询用户失败")
	}
	return rows, total, nil
}

func (s *Service) CreateUser(ctx context.Context, actorID, username, phone, password string) (store.AppUser, error) {
	if len(password) < 8 {
		return store.AppUser{}, errs.BadRequest("WEAK_PASSWORD", "密码至少需要8位")
	}
	if !phoneRe.MatchString(phone) {
		return store.AppUser{}, errs.BadRequest("INVALID_PHONE", "手机号格式不正确")
	}
	if _, err := s.store.FindUserByUsernameOrPhone(ctx, username, phone); err == nil {
		return store.AppUser{}, errs.Conflict("USER_EXISTS", "用户名或手机号已存在")
	} else if err != store.ErrNotFound {
		return store.AppUser{}, errs.Internal("查询账号失败")
	}
	hash, err := auth.HashPassword(password)
	if err != nil {
		return store.AppUser{}, errs.Internal("密码加密失败")
	}
	user, err := s.store.CreateUser(ctx, username, phone, hash)
	if err != nil {
		return store.AppUser{}, errs.Internal("创建用户失败")
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, UserID: &user.ID, Action: "user_create", Result: "success", Payload: []byte(`{}`)})
	return user, nil
}

func (s *Service) UpdateUserStatus(ctx context.Context, actorID, userID, status string) (store.AppUser, error) {
	if status != "active" && status != "disabled" {
		return store.AppUser{}, errs.BadRequest("INVALID_STATUS", "状态只能是 active 或 disabled")
	}
	if _, err := s.store.FindUserByID(ctx, userID); err == store.ErrNotFound {
		return store.AppUser{}, errs.NotFound("USER_NOT_FOUND", "用户不存在")
	} else if err != nil {
		return store.AppUser{}, errs.Internal("查询用户失败")
	}
	if err := s.store.UpdateUserStatus(ctx, userID, status); err != nil {
		return store.AppUser{}, errs.Internal("更新用户失败")
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, UserID: &userID, Action: "user_" + status, Result: "success", Payload: []byte(`{}`)})
	user, _ := s.store.FindUserByID(ctx, userID)
	return user, nil
}

func (s *Service) ResetPassword(ctx context.Context, actorID, userID, password string) error {
	if len(password) < 8 {
		return errs.BadRequest("WEAK_PASSWORD", "密码至少需要8位")
	}
	if _, err := s.store.FindUserByID(ctx, userID); err == store.ErrNotFound {
		return errs.NotFound("USER_NOT_FOUND", "用户不存在")
	} else if err != nil {
		return errs.Internal("查询用户失败")
	}
	hash, err := auth.HashPassword(password)
	if err != nil {
		return errs.Internal("密码加密失败")
	}
	if err := s.store.UpdateUserPassword(ctx, userID, hash); err != nil {
		return errs.Internal("重置密码失败")
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, UserID: &userID, Action: "password_reset", Result: "success", Payload: []byte(`{}`)})
	return nil
}

func (s *Service) DeleteUser(ctx context.Context, actorID, userID string) error {
	if _, err := s.store.FindUserByID(ctx, userID); err == store.ErrNotFound {
		return errs.NotFound("USER_NOT_FOUND", "用户不存在")
	} else if err != nil {
		return errs.Internal("查询用户失败")
	}
	// Release bindings (device assets stay and return to waiting_bind).
	rows, _ := s.store.ListDevicesForUser(ctx, userID)
	_ = s.store.DeactivateBindingsForUser(ctx, userID)
	for _, r := range rows {
		_ = s.store.MarkDeviceUnbound(ctx, r.DeviceAsset.ID)
	}
	if err := s.store.DeleteUser(ctx, userID); err != nil {
		return errs.Internal("删除用户失败")
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, UserID: &userID, Action: "user_delete", Result: "success", Payload: []byte(`{}`)})
	return nil
}

func (s *Service) ListDevices(ctx context.Context, search, bindingStatus string, limit, offset int) ([]store.DeviceAsset, int, error) {
	rows, total, err := s.store.ListAllDevices(ctx, search, bindingStatus, limit, offset)
	if err != nil {
		return nil, 0, errs.Internal("查询设备失败")
	}
	return rows, total, nil
}

func (s *Service) DeviceDetail(ctx context.Context, id string) (store.DeviceAsset, []store.BindingUserRow, error) {
	device, err := s.store.FindDeviceByID(ctx, id)
	if err == store.ErrNotFound {
		return store.DeviceAsset{}, nil, errs.NotFound("DEVICE_NOT_FOUND", "设备不存在")
	}
	if err != nil {
		return store.DeviceAsset{}, nil, errs.Internal("查询设备失败")
	}
	bindings, err := s.store.ListActiveBindingsForDevice(ctx, id)
	if err != nil {
		return store.DeviceAsset{}, nil, errs.Internal("查询绑定关系失败")
	}
	return device, bindings, nil
}

func (s *Service) IdentityFull(ctx context.Context, id string) (string, error) {
	device, err := s.store.FindDeviceByID(ctx, id)
	if err == store.ErrNotFound {
		return "", errs.NotFound("DEVICE_NOT_FOUND", "设备不存在")
	}
	if err != nil {
		return "", errs.Internal("查询设备失败")
	}
	return store.Str(device.SimIccidFull), nil
}

func (s *Service) Lifecycle(ctx context.Context, actorID, id, status, remark string) error {
	allowed := map[string]bool{"registered": true, "testing": true, "ready_to_ship": true, "shipped": true, "waiting_bind": true, "bound": true, "repair": true, "returned": true, "scrapped": true}
	if !allowed[status] {
		return errs.BadRequest("INVALID_LIFECYCLE", "未知的设备生命周期状态")
	}
	if _, err := s.store.FindDeviceByID(ctx, id); err == store.ErrNotFound {
		return errs.NotFound("DEVICE_NOT_FOUND", "设备不存在")
	} else if err != nil {
		return errs.Internal("查询设备失败")
	}
	if err := s.store.UpdateDeviceLifecycle(ctx, id, status, remark); err != nil {
		return errs.Internal("更新生命周期失败")
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, DeviceAssetID: &id, Action: "lifecycle_" + status, Result: "success", Message: strPtr(remark), Payload: []byte(`{}`)})
	return nil
}

func (s *Service) Bind(ctx context.Context, actorID, deviceID, userID, role, source string) error {
	if role != "owner" && role != "shared" {
		return errs.BadRequest("INVALID_ROLE", "角色只能是 owner 或 shared")
	}
	if _, err := s.store.FindUserByID(ctx, userID); err == store.ErrNotFound {
		return errs.NotFound("USER_NOT_FOUND", "用户不存在")
	} else if err != nil {
		return errs.Internal("查询用户失败")
	}
	if _, err := s.store.FindDeviceByID(ctx, deviceID); err == store.ErrNotFound {
		return errs.NotFound("DEVICE_NOT_FOUND", "设备不存在")
	} else if err != nil {
		return errs.Internal("查询设备失败")
	}
	if role == "owner" {
		if _, err := s.store.FindActiveOwner(ctx, deviceID); err == nil {
			return errs.Conflict("DEVICE_BOUND", "设备已有所有者")
		} else if err != store.ErrNotFound {
			return errs.Internal("查询绑定关系失败")
		}
	} else {
		settings, _ := s.store.GetGlobalSettings(ctx)
		limit := settings.ShareLimit
		if limit <= 0 {
			limit = 3
		}
		n, _ := s.store.CountActiveSharedBindings(ctx, deviceID)
		if int64(n) >= limit {
			return errs.Conflict("SHARE_LIMIT_REACHED", "共享用户数量已达上限")
		}
	}
	_, err := s.store.CreateBinding(ctx, store.DeviceBinding{UserID: userID, DeviceAssetID: deviceID, Role: role, Status: "active", Permission: "view_control", BindSource: source, AuthorizationRevision: 1})
	if err != nil {
		return errs.Conflict("BINDING_EXISTS", "绑定关系已存在")
	}
	if role == "owner" {
		user, _ := s.store.FindUserByID(ctx, userID)
		device, _ := s.store.FindDeviceByID(ctx, deviceID)
		_ = s.store.MarkDeviceBound(ctx, deviceID, user.Phone+"-"+store.Str(device.ModuleSN))
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, UserID: &userID, DeviceAssetID: &deviceID, Action: "bind_" + role, Result: "success", Payload: []byte(`{}`)})
	return nil
}

func (s *Service) Unbind(ctx context.Context, actorID, deviceID, userID string) error {
	if _, err := s.store.FindActiveBinding(ctx, userID, deviceID); err == store.ErrNotFound {
		return errs.NotFound("BINDING_NOT_FOUND", "绑定关系不存在")
	} else if err != nil {
		return errs.Internal("查询绑定关系失败")
	}
	_ = s.store.DeactivateUserBinding(ctx, userID, deviceID)
	_, ownerErr := s.store.FindActiveOwner(ctx, deviceID)
	if ownerErr != nil {
		_ = s.store.MarkDeviceUnbound(ctx, deviceID)
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, UserID: &userID, DeviceAssetID: &deviceID, Action: "unbind", Result: "success", Message: strPtr("unbound by admin"), Payload: []byte(`{}`)})
	return nil
}

func (s *Service) SendCommand(ctx context.Context, actorID, deviceID, method string, params json.RawMessage) (command.CommandView, error) {
	clientRequestID := "admin-" + uuid.NewString()
	if owner, err := s.store.FindActiveOwner(ctx, deviceID); err == nil {
		ownerUser, uerr := s.store.FindUserByID(ctx, owner.UserID)
		if uerr != nil {
			return command.CommandView{}, errs.Internal("查询所有者失败")
		}
		view, cerr := s.commands.Create(ctx, ownerUser, deviceID, method, params, clientRequestID)
		if cerr != nil {
			return command.CommandView{}, cerr
		}
		_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, DeviceAssetID: &deviceID, Action: "command_" + method, Result: "success", Message: strPtr(view.CommandID), Payload: []byte(`{}`)})
		return view, nil
	} else if err != store.ErrNotFound {
		return command.CommandView{}, errs.Internal("查询绑定关系失败")
	}

	view, cerr := s.commands.CreateAdmin(ctx, deviceID, method, params, clientRequestID)
	if cerr != nil {
		return command.CommandView{}, cerr
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, DeviceAssetID: &deviceID, Action: "command_" + method, Result: "success", Message: strPtr(view.CommandID), Payload: []byte(`{}`)})
	return view, nil
}

func (s *Service) GetSettings(ctx context.Context) (store.GlobalSettings, error) {
	g, err := s.store.GetGlobalSettings(ctx)
	if err != nil {
		return store.GlobalSettings{}, errs.Internal("查询全局配置失败")
	}
	return g, nil
}

func (s *Service) UpdateSettings(ctx context.Context, actorID string, locationInterval, heartbeatInterval, commandAckTimeout, shareLimit int64) (store.GlobalSettings, error) {
	if locationInterval < 10 || locationInterval > 1800 {
		return store.GlobalSettings{}, errs.BadRequest("INVALID_INTERVAL", "位置间隔必须在10-1800秒之间")
	}
	if heartbeatInterval < 60 || heartbeatInterval > 1800 {
		return store.GlobalSettings{}, errs.BadRequest("INVALID_INTERVAL", "心跳间隔必须在60-1800秒之间")
	}
	if commandAckTimeout < 3 || commandAckTimeout > 120 {
		return store.GlobalSettings{}, errs.BadRequest("INVALID_TIMEOUT", "回执超时必须在3-120秒之间")
	}
	if shareLimit < 0 || shareLimit > 100 {
		return store.GlobalSettings{}, errs.BadRequest("INVALID_SHARE_LIMIT", "共享上限不合法")
	}
	g, err := s.store.UpdateGlobalSettings(ctx, locationInterval, heartbeatInterval, commandAckTimeout, shareLimit)
	if err != nil {
		return store.GlobalSettings{}, errs.Internal("更新全局配置失败")
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, Action: "settings_update", Result: "success", Payload: []byte(`{}`)})
	return g, nil
}

func (s *Service) ListLogs(ctx context.Context, f store.AuditFilter) ([]store.AuditLog, int, error) {
	rows, total, err := s.store.ListAuditLogs(ctx, f)
	if err != nil {
		return nil, 0, errs.Internal("查询操作日志失败")
	}
	return rows, total, nil
}

func strPtr(v string) *string {
	if v == "" {
		return nil
	}
	return &v
}

// CreateDevice manually registers a device asset for factory/ops workflows.
func (s *Service) CreateDevice(ctx context.Context, actorID, moduleSN, productModel, displayName string) (store.DeviceAsset, error) {
	sn := strings.TrimSpace(moduleSN)
	if len(sn) < 8 || len(sn) > 128 {
		return store.DeviceAsset{}, errs.BadRequest("INVALID_SN", "moduleSn is required")
	}
	if _, err := s.store.FindDeviceBySN(ctx, sn); err == nil {
		return store.DeviceAsset{}, errs.Conflict("DEVICE_EXISTS", "设备已存在")
	} else if err != store.ErrNotFound {
		return store.DeviceAsset{}, errs.Internal("查询设备失败")
	}
	if displayName == "" {
		displayName = sn
	}
	if productModel == "" {
		productModel = "EG800K"
	}
	buf := make([]byte, 16)
	_, _ = rand.Read(buf)
	mqttUsername := "GT_" + strings.ToUpper(hex.EncodeToString(buf))
	buf = make([]byte, 5)
	_, _ = rand.Read(buf)
	bindCode := "GTBIND-" + strings.ToUpper(hex.EncodeToString(buf))
	device, err := s.store.CreateDeviceAsset(ctx, store.DeviceAsset{
		ProductType:      "tbox",
		ProductModel:     productModel,
		DisplayName:      displayName,
		ModuleSN:         &sn,
		MqttUsername:     mqttUsername,
		BindCode:         bindCode,
		BindCodeStatus:   "unused",
		BindingStatus:    "waiting_bind",
		ProductionStatus: "registered",
	})
	if err != nil {
		return store.DeviceAsset{}, errs.Internal("创建设备失败")
	}
	_ = s.store.InsertAudit(ctx, store.AuditLog{ActorType: "admin", ActorID: &actorID, DeviceAssetID: &device.ID, Action: "device_create", Result: "success", Payload: []byte(`{}`)})
	return device, nil
}
