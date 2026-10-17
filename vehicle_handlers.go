package httpapi

import (
	"context"
	"encoding/json"
	"strings"

	"github.com/gin-gonic/gin"

	"gtserver/internal/errs"
	"gtserver/internal/store"
)

type vehicleModuleInput struct {
	LocalID        string          `json:"localId"`
	ServerModuleID string          `json:"serverModuleId"`
	Type           string          `json:"type"`
	HardwareKey    string          `json:"hardwareKey"`
	DisplayName    string          `json:"displayName"`
	ModelCode      string          `json:"modelCode"`
	ModuleSN       string          `json:"moduleSn"`
	IMEI           string          `json:"imei"`
	Details        json.RawMessage `json:"details"`
}

type vehicleSyncInput struct {
	LocalID         string               `json:"localId"`
	DisplayName     string               `json:"displayName"`
	ProfileKey      string               `json:"profileKey"`
	ServerVehicleID string               `json:"serverVehicleId"`
	Modules         []vehicleModuleInput `json:"modules"`
}

func strOrNil(s string) *string {
	s = strings.TrimSpace(s)
	if s == "" {
		return nil
	}
	return &s
}

func derefOrEmpty(s *string) string {
	if s == nil {
		return ""
	}
	return *s
}

func (s *Server) upsertVehicleContainer(ctx context.Context, userID string, v vehicleSyncInput) (string, error) {
	dn := strOrNil(v.DisplayName)
	pk := strOrNil(v.ProfileKey)
	if v.ServerVehicleID != "" {
		if _, err := s.store.FindContainer(ctx, v.ServerVehicleID, userID); err == nil {
			if uerr := s.store.UpdateContainer(ctx, v.ServerVehicleID, userID, dn, pk); uerr != nil {
				return "", errs.Internal("更新车辆失败")
			}
			return v.ServerVehicleID, nil
		} else if err != store.ErrNotFound {
			return "", errs.Internal("查询车辆失败")
		}
	}
	code, err := s.store.NextDisplayCode(ctx, userID)
	if err != nil {
		return "", errs.Internal("分配车辆编号失败")
	}
	c, err := s.store.CreateContainer(ctx, userID, code, dn, pk)
	if err != nil {
		return "", errs.Internal("创建车辆失败")
	}
	return c.ID, nil
}

func (s *Server) upsertVehicleModule(ctx context.Context, userID, containerID string, m vehicleModuleInput) error {
	dn := strOrNil(m.DisplayName)
	mc := strOrNil(m.ModelCode)
	details := m.Details
	if len(details) == 0 {
		details = json.RawMessage(`{}`)
	}
	moduleType := strings.ToUpper(strings.TrimSpace(m.Type))
	hw := strings.ToUpper(strings.TrimSpace(m.HardwareKey))
	if moduleType == "" || hw == "" {
		return errs.BadRequest("INVALID_MODULE", "设备模块缺少类型或硬件标识")
	}
	if m.ServerModuleID != "" {
		if _, err := s.store.FindModule(ctx, m.ServerModuleID, userID); err == nil {
			return s.store.UpdateModule(ctx, m.ServerModuleID, dn, mc, details)
		}
	}
	if existing, err := s.store.FindModuleByHardwareKey(ctx, userID, hw); err == nil {
		return s.store.UpdateModule(ctx, existing.ID, dn, mc, details)
	} else if err != store.ErrNotFound {
		return errs.Internal("查询设备模块失败")
	}
	if _, err := s.store.CreateModule(ctx, containerID, moduleType, hw, dn, mc, details); err != nil {
		return errs.Internal("创建设备模块失败")
	}
	return nil
}

func (s *Server) buildVehicleSnapshot(ctx context.Context, userID string) ([]map[string]any, error) {
	containers, err := s.store.ListContainers(ctx, userID)
	if err != nil {
		return nil, errs.Internal("查询车辆失败")
	}
	modules, err := s.store.ListModulesForUser(ctx, userID)
	if err != nil {
		return nil, errs.Internal("查询设备模块失败")
	}
	byContainer := map[string][]store.VehicleModule{}
	byHw := map[string]store.VehicleModule{}
	for _, m := range modules {
		byContainer[m.ContainerID] = append(byContainer[m.ContainerID], m)
		byHw[strings.ToUpper(m.HardwareKey)] = m
	}

	devices, err := s.device.List(ctx, userID)
	if err != nil {
		devices = []store.DeviceView{}
	}
	var fallbackContainerID string
	if len(containers) > 0 {
		fallbackContainerID = containers[0].ID
	}
	for _, dv := range devices {
		hw := tboxHardwareKey(dv)
		if hw == "" {
			continue
		}
		if _, exists := byHw[strings.ToUpper(hw)]; exists {
			continue
		}
		if fallbackContainerID == "" {
			code, cerr := s.store.NextDisplayCode(ctx, userID)
			if cerr != nil {
				return nil, errs.Internal("分配车辆编号失败")
			}
			c, cerr := s.store.CreateContainer(ctx, userID, code, strOrNil(dv.DisplayName), nil)
			if cerr != nil {
				return nil, errs.Internal("创建车辆失败")
			}
			fallbackContainerID = c.ID
			containers = append(containers, c)
		}
		created, cerr := s.store.CreateModule(ctx, fallbackContainerID, "TBOX", hw, strOrNil(dv.DisplayName), strOrNil(dv.ModelCode), tboxModuleDetails(dv))
		if cerr != nil {
			return nil, errs.Internal("创建设备模块失败")
		}
		byContainer[fallbackContainerID] = append(byContainer[fallbackContainerID], created)
		byHw[strings.ToUpper(hw)] = created
	}

	out := make([]map[string]any, 0, len(containers))
	for _, c := range containers {
		mods := byContainer[c.ID]
		modArr := make([]map[string]any, 0, len(mods))
		for _, m := range mods {
			modArr = append(modArr, map[string]any{
				"id":           m.ID,
				"type":         m.ModuleType,
				"hardwareKey":  m.HardwareKey,
				"displayName":  derefOrEmpty(m.DisplayName),
				"modelCode":    derefOrEmpty(m.ModelCode),
				"bindingState": "BOUND",
				"details":      m.Details,
			})
		}
		out = append(out, map[string]any{
			"id":          c.ID,
			"displayCode": c.DisplayCode,
			"displayName": derefOrEmpty(c.DisplayName),
			"profileKey":  derefOrEmpty(c.ProfileKey),
			"modules":     modArr,
		})
	}
	return out, nil
}

func tboxHardwareKey(dv store.DeviceView) string {
	if dv.ModuleImei != "" {
		return "TBOX_IMEI:" + strings.ToUpper(strings.TrimSpace(dv.ModuleImei))
	}
	if dv.ModuleSN != "" {
		return "TBOX_SN:" + strings.ToUpper(strings.TrimSpace(dv.ModuleSN))
	}
	if dv.ID != "" {
		return "TBOX_ID:" + strings.ToUpper(strings.TrimSpace(dv.ID))
	}
	return ""
}

func tboxModuleDetails(dv store.DeviceView) json.RawMessage {
	m := map[string]any{
		"serverDeviceId": dv.ID,
		"moduleSn":       dv.ModuleSN,
		"imei":           dv.ModuleImei,
		"latitude":       dv.Latitude,
		"longitude":      dv.Longitude,
	}
	if dv.LocationUpdatedAt != nil {
		m["locationUpdatedAt"] = dv.LocationUpdatedAt.UnixMilli()
	}
	b, _ := json.Marshal(m)
	return b
}

func (s *Server) appVehiclesSync(c *gin.Context) {
	userID := currentAppUser(c).ID
	var req struct {
		Vehicles []vehicleSyncInput `json:"vehicles"`
	}
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	for _, v := range req.Vehicles {
		containerID, err := s.upsertVehicleContainer(c.Request.Context(), userID, v)
		if err != nil {
			fail(c, err)
			return
		}
		for _, m := range v.Modules {
			if err := s.upsertVehicleModule(c.Request.Context(), userID, containerID, m); err != nil {
				fail(c, err)
				return
			}
		}
	}
	snap, err := s.buildVehicleSnapshot(c.Request.Context(), userID)
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, snap)
}

func (s *Server) appVehiclesList(c *gin.Context) {
	snap, err := s.buildVehicleSnapshot(c.Request.Context(), currentAppUser(c).ID)
	if err != nil {
		fail(c, err)
		return
	}
	ok(c, snap)
}

func (s *Server) appVehicleCreate(c *gin.Context) {
	userID := currentAppUser(c).ID
	var req struct {
		Module vehicleModuleInput `json:"module"`
	}
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	containerID, err := s.upsertVehicleContainer(c.Request.Context(), userID, vehicleSyncInput{})
	if err != nil {
		fail(c, err)
		return
	}
	if err := s.upsertVehicleModule(c.Request.Context(), userID, containerID, req.Module); err != nil {
		fail(c, err)
		return
	}
	okCreated(c, gin.H{"id": containerID})
}

func (s *Server) appVehicleAttachModule(c *gin.Context) {
	userID := currentAppUser(c).ID
	vehicleID := c.Param("id")
	if _, err := s.store.FindContainer(c.Request.Context(), vehicleID, userID); err != nil {
		failMessage(c, 404, "VEHICLE_NOT_FOUND", "车辆不存在")
		return
	}
	var m vehicleModuleInput
	if err := c.ShouldBindJSON(&m); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	if err := s.upsertVehicleModule(c.Request.Context(), userID, vehicleID, m); err != nil {
		fail(c, err)
		return
	}
	okCreated(c, gin.H{"attached": true})
}

func (s *Server) appVehicleDetachModule(c *gin.Context) {
	if err := s.store.DeleteModule(c.Request.Context(), c.Param("moduleId"), currentAppUser(c).ID); err != nil {
		failMessage(c, 404, "MODULE_NOT_FOUND", "设备模块不存在")
		return
	}
	ok(c, gin.H{"detached": true})
}

func (s *Server) appVehicleDelete(c *gin.Context) {
	if err := s.store.DeleteContainer(c.Request.Context(), c.Param("id"), currentAppUser(c).ID); err != nil {
		failMessage(c, 404, "VEHICLE_NOT_FOUND", "车辆不存在")
		return
	}
	ok(c, gin.H{"deleted": true})
}

type vehicleCommandRequest struct {
	VehicleID       string          `json:"vehicleId"`
	ModuleID        string          `json:"moduleId"`
	Method          string          `json:"method"`
	Params          json.RawMessage `json:"params"`
	ClientRequestID string          `json:"clientRequestId"`
}

func (s *Server) appVehicleCommand(c *gin.Context) {
	var req vehicleCommandRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		failMessage(c, 400, "INVALID_PARAMS", "请求参数错误")
		return
	}
	userID := currentAppUser(c).ID
	mod, err := s.store.FindModule(c.Request.Context(), req.ModuleID, userID)
	if err != nil {
		failMessage(c, 404, "MODULE_NOT_FOUND", "设备模块不存在")
		return
	}
	deviceID := moduleServerDeviceID(mod.Details)
	if deviceID == "" {
		failMessage(c, 400, "INVALID_MODULE", "设备模块缺少服务器设备标识")
		return
	}
	view, err := s.commands.Create(c.Request.Context(), currentAppUser(c), deviceID, req.Method, req.Params, req.ClientRequestID)
	if err != nil {
		fail(c, err)
		return
	}
	okCreated(c, gin.H{
		"id":              view.CommandID,
		"commandId":       view.CommandID,
		"method":          view.Method,
		"status":          view.Status,
		"message":         view.Message,
		"clientRequestId": view.ClientRequestID,
	})
}

func moduleServerDeviceID(details json.RawMessage) string {
	var m map[string]any
	if json.Unmarshal(details, &m) != nil {
		return ""
	}
	if id, ok := m["serverDeviceId"].(string); ok {
		return id
	}
	return ""
}