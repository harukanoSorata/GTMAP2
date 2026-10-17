package command

import (
	"context"
	"encoding/json"
	"time"

	"gtserver/internal/errs"
	"gtserver/internal/store"
	"github.com/google/uuid"
)

// Publisher delivers a command payload to one device over MQTT.
type Publisher interface {
	PublishCommand(sn, messageID string, payload []byte) error
}

var allowedMethods = map[string]bool{
	"ping": true, "getStatus": true, "getLocation": true, "syncLocation": true,
	"syncDeviceIdentity": true, "setLocationInterval": true, "setHeartbeatInterval": true,
	"reboot": true, "setLock": true, "vehicleControl": true,
}

type CommandView struct {
	CommandID       string          `json:"commandId"`
	Method          string          `json:"method"`
	Status          string          `json:"status"`
	Message         string          `json:"message,omitempty"`
	SubmittedAt     time.Time       `json:"submittedAt"`
	DeviceTime      string          `json:"deviceTime,omitempty"`
	ClientRequestID string          `json:"clientRequestId,omitempty"`
	Response        json.RawMessage `json:"response,omitempty"`
}

type Service struct {
	store     *store.Store
	publisher Publisher
}

func New(s *store.Store, p Publisher) *Service {
	return &Service{store: s, publisher: p}
}

func view(c store.CommandRecord) CommandView {
	return CommandView{
		CommandID:       c.ID,
		Method:          c.Method,
		Status:          c.Status,
		Message:         deref(c.Message),
		SubmittedAt:     c.SubmittedAt,
		DeviceTime:      deref(c.DeviceTime),
		ClientRequestID: c.ClientRequestID,
		Response:        c.Response,
	}
}

func (s *Service) Create(ctx context.Context, user store.AppUser, deviceID, method string, params json.RawMessage, clientRequestID string) (CommandView, error) {
	if !allowedMethods[method] {
		return CommandView{}, errs.BadRequest("INVALID_METHOD", "不支持的设备命令")
	}
	if len(clientRequestID) == 0 || len(clientRequestID) > 128 {
		return CommandView{}, errs.BadRequest("INVALID_CLIENT_REQUEST_ID", "clientRequestId is required")
	}
	if len(params) == 0 {
		params = json.RawMessage(`{}`)
	}
	var p map[string]any
	if err := json.Unmarshal(params, &p); err != nil || p == nil {
		return CommandView{}, errs.BadRequest("INVALID_PARAMS", "params must be a JSON object")
	}

	binding, err := s.store.FindActiveBinding(ctx, user.ID, deviceID)
	if err == store.ErrNotFound {
		return CommandView{}, errs.NotFound("DEVICE_NOT_FOUND", "设备不存在或未绑定")
	}
	if err != nil {
		return CommandView{}, errs.Internal("查询绑定关系失败")
	}
	if binding.Permission != "view_control" && binding.Permission != "control" {
		return CommandView{}, errs.Forbidden("COMMAND_FORBIDDEN", "当前账号无控制权限")
	}
	asset, err := s.store.FindDeviceByID(ctx, deviceID)
	if err != nil {
		return CommandView{}, errs.NotFound("DEVICE_NOT_FOUND", "设备不存在")
	}
	if asset.OnlineStatus != "online" {
		return CommandView{}, errs.Conflict("DEVICE_OFFLINE", "设备当前离线")
	}
	if asset.ProductionStatus == "scrapped" || asset.ProductionStatus == "returned" {
		return CommandView{}, errs.Forbidden("COMMAND_FORBIDDEN", "设备生命周期不允许控制")
	}

	settings, err := s.store.GetGlobalSettings(ctx)
	if err != nil {
		settings = store.GlobalSettings{CommandAckTimeoutSeconds: 10}
	}
	messageID := uuid.NewString()
	deadline := time.Now().Add(time.Duration(settings.CommandAckTimeoutSeconds) * time.Second)

	record, err := s.store.CreateCommand(ctx, store.CommandRecord{
		UserID:          strPtr(user.ID),
		DeviceAssetID:   deviceID,
		Method:          method,
		Params:          params,
		ClientRequestID: clientRequestID,
		Status:          "submitted",
		Message:         strPtr("命令已提交"),
		AckDeadline:     &deadline,
	})
	if err != nil {
		return CommandView{}, errs.Internal("创建命令失败")
	}

	payload, _ := json.Marshal(map[string]any{"method": method, "params": p})
	if s.publisher != nil {
		if err := s.publisher.PublishCommand(deref(asset.ModuleSN), messageID, payload); err != nil {
			_ = s.store.FinishCommand(ctx, record.ID, "failed", "命令下发失败", "", nil)
			return CommandView{}, errs.Internal("命令下发失败")
		}
		_ = s.store.MarkCommandPublished(ctx, record.ID, messageID, deadline)
	}

	out, _ := s.store.GetCommand(ctx, record.ID)
	return view(out), nil
}

func (s *Service) CreateAdmin(ctx context.Context, deviceID, method string, params json.RawMessage, clientRequestID string) (CommandView, error) {
	if !allowedMethods[method] {
		return CommandView{}, errs.BadRequest("INVALID_METHOD", "不支持的设备命令")
	}
	if len(clientRequestID) == 0 || len(clientRequestID) > 128 {
		return CommandView{}, errs.BadRequest("INVALID_CLIENT_REQUEST_ID", "clientRequestId is required")
	}
	if len(params) == 0 {
		params = json.RawMessage(`{}`)
	}
	var p map[string]any
	if err := json.Unmarshal(params, &p); err != nil || p == nil {
		return CommandView{}, errs.BadRequest("INVALID_PARAMS", "params must be a JSON object")
	}

	asset, err := s.store.FindDeviceByID(ctx, deviceID)
	if err != nil {
		return CommandView{}, errs.NotFound("DEVICE_NOT_FOUND", "设备不存在")
	}
	if asset.OnlineStatus != "online" {
		return CommandView{}, errs.Conflict("DEVICE_OFFLINE", "设备当前离线")
	}
	if asset.ProductionStatus == "scrapped" || asset.ProductionStatus == "returned" {
		return CommandView{}, errs.Forbidden("COMMAND_FORBIDDEN", "设备生命周期不允许控制")
	}

	settings, err := s.store.GetGlobalSettings(ctx)
	if err != nil {
		settings = store.GlobalSettings{CommandAckTimeoutSeconds: 10}
	}
	messageID := uuid.NewString()
	deadline := time.Now().Add(time.Duration(settings.CommandAckTimeoutSeconds) * time.Second)

	record, err := s.store.CreateCommand(ctx, store.CommandRecord{
		DeviceAssetID:   deviceID,
		Method:          method,
		Params:          params,
		ClientRequestID: clientRequestID,
		Status:          "submitted",
		Message:         strPtr("命令已提交"),
		AckDeadline:     &deadline,
	})
	if err != nil {
		return CommandView{}, errs.Internal("创建命令失败")
	}

	payload, _ := json.Marshal(map[string]any{"method": method, "params": p})
	if s.publisher != nil {
		if err := s.publisher.PublishCommand(deref(asset.ModuleSN), messageID, payload); err != nil {
			_ = s.store.FinishCommand(ctx, record.ID, "failed", "命令下发失败", "", nil)
			return CommandView{}, errs.Internal("命令下发失败")
		}
		_ = s.store.MarkCommandPublished(ctx, record.ID, messageID, deadline)
	}

	out, _ := s.store.GetCommand(ctx, record.ID)
	return view(out), nil
}

func (s *Service) Status(ctx context.Context, userID, commandID string) (CommandView, error) {
	record, err := s.store.GetCommandForUser(ctx, userID, commandID)
	if err == store.ErrNotFound {
		return CommandView{}, errs.NotFound("COMMAND_NOT_FOUND", "命令不存在")
	}
	if err != nil {
		return CommandView{}, errs.Internal("查询命令失败")
	}
	return view(record), nil
}

type deviceResponse struct {
	Result  *int            `json:"result"`
	Message string          `json:"message"`
	Method  string          `json:"method"`
	Data    json.RawMessage `json:"data"`
	ErrCode string          `json:"errcode"`
}

// HandleResponse correlates a device RPC response with a command by message ID.
func (s *Service) HandleResponse(ctx context.Context, messageID string, payload []byte) error {
	record, err := s.store.GetCommandByMessageID(ctx, messageID)
	if err == store.ErrNotFound {
		return nil
	}
	if err != nil {
		return err
	}
	if record.Status == "success" || record.Status == "failed" || record.Status == "timeout" || record.Status == "offline" {
		return nil
	}

	var resp deviceResponse
	_ = json.Unmarshal(payload, &resp)
	status := "success"
	if resp.Result == nil {
		status = "failed"
	} else if *resp.Result != 0 || resp.ErrCode != "" {
		status = "failed"
	}
	message := resp.Message
	if resp.Data != nil && len(resp.Data) > 0 {
		var data map[string]any
		if json.Unmarshal(resp.Data, &data) == nil && data["ok"] == false {
			status = "failed"
			if message == "" || message == "success" {
				message = derefAny(data["error"])
			}
		}
	}
	if status == "failed" && message == "" {
		message = "设备执行失败"
	}
	_ = s.store.MarkCommandAcknowledged(ctx, record.ID)
	return s.store.FinishCommand(ctx, record.ID, status, message, "", payload)
}

// TimeoutOnce marks overdue commands as timed out.
func (s *Service) TimeoutOnce(ctx context.Context) (int, error) {
	rows, err := s.store.ListPendingCommands(ctx, 500)
	if err != nil {
		return 0, err
	}
	for _, r := range rows {
		_ = s.store.MarkCommandTimeout(ctx, r.ID)
	}
	return len(rows), nil
}

// MarkDeviceOffline moves pending commands of an offline device to "offline".
func (s *Service) MarkDeviceOffline(ctx context.Context, deviceID string) {
	rows, _ := s.store.ListPendingOfflineCommands(ctx, deviceID)
	for _, r := range rows {
		_ = s.store.MarkCommandOffline(ctx, r.ID)
	}
}

func deref(p *string) string {
	if p == nil {
		return ""
	}
	return *p
}

func derefAny(v any) string {
	if v == nil {
		return ""
	}
	switch x := v.(type) {
	case string:
		return x
	default:
		return ""
	}
}

func strPtr(s string) *string { return &s }
func (s *Service) SetPublisher(p Publisher) { s.publisher = p }