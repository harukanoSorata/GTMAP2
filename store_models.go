package store

import (
	"encoding/json"
	"time"
)

type AppUser struct {
	ID           string
	Username     string
	Phone        string
	PasswordHash string
	Status       string
	TokenVersion int64
	RegisteredAt time.Time
	LastLoginAt  *time.Time
	CreatedAt    time.Time
	UpdatedAt    time.Time
}

type AdminUser struct {
	ID           string
	Username     string
	PasswordHash string
	Role         string
	Status       string
	TokenVersion int64
}

type DeviceAsset struct {
	ID                   string
	ProductType          string
	ProductModel         string
	DisplayName          string
	FactorySerial        *string
	ModuleIMEI           *string
	ModuleSN             *string
	ModuleModel          *string
	ModuleModelDetail    *string
	ModuleModelRaw       *string
	ModuleFw             *string
	SimIccidFull         *string
	SimIccidHead         *string
	SimIccidTail         *string
	SimIccidMasked       *string
	MqttUsername         string
	BindCode             string
	BindCodeStatus       string
	BindingStatus        string
	ProductionStatus     string
	LastValidLat         *float64
	LastValidLon         *float64
	LastValidLocationAt  *time.Time
	LastMessageAt        *time.Time
	OnlineStatus         string
	OnlineReason         *string
	PresenceDeadline     *time.Time
	ConfigRevision       int64
	ConfigAppliedRevision int64
	ConfigLastError      *string
	FirstRegisteredAt    *time.Time
	LastRegisteredAt     *time.Time
	Remark               *string
	CreatedAt            time.Time
	UpdatedAt            time.Time
}

// DeviceView is the sanitized shape returned to app clients.
type DeviceView struct {
	ID                string     `json:"id"`
	ProductType       string     `json:"productType"`
	ProductModel      string     `json:"productModel"`
	DisplayName       string     `json:"displayName"`
	ModuleSN          string     `json:"moduleSn,omitempty"`
	ModuleImei        string     `json:"moduleImei,omitempty"`
	ModelCode         string     `json:"modelCode,omitempty"`
	Online            bool       `json:"online"`
	OnlineStatus      string     `json:"onlineStatus"`
	BindingStatus     string     `json:"bindingStatus"`
	ProductionStatus  string     `json:"productionStatus"`
	Role              string     `json:"role,omitempty"`
	Permission        string     `json:"permission,omitempty"`
	Latitude          *float64   `json:"latitude,omitempty"`
	Longitude         *float64   `json:"longitude,omitempty"`
	LocationUpdatedAt *time.Time `json:"locationUpdatedAt,omitempty"`
	LastMessageAt     *time.Time `json:"lastMessageAt,omitempty"`
	SimIccidMasked    string     `json:"simIccidMasked,omitempty"`
	SimIccidHead      string     `json:"simIccidHead,omitempty"`
	SimIccidTail      string     `json:"simIccidTail,omitempty"`
	ModuleFw          string     `json:"moduleFw,omitempty"`
}

func (d DeviceAsset) View(role, permission string) DeviceView {
	return DeviceView{
		ID:                d.ID,
		ProductType:       d.ProductType,
		ProductModel:      d.ProductModel,
		DisplayName:       d.DisplayName,
		ModuleSN:          Str(d.ModuleSN),
		ModuleImei:        Str(d.ModuleIMEI),
		ModelCode:         Str(d.ModuleModel),
		Online:            d.OnlineStatus == "online",
		OnlineStatus:      d.OnlineStatus,
		BindingStatus:     d.BindingStatus,
		ProductionStatus:  d.ProductionStatus,
		Role:              role,
		Permission:        permission,
		Latitude:          d.LastValidLat,
		Longitude:         d.LastValidLon,
		LocationUpdatedAt: d.LastValidLocationAt,
		LastMessageAt:     d.LastMessageAt,
		SimIccidMasked:    Str(d.SimIccidMasked),
		SimIccidHead:      Str(d.SimIccidHead),
		SimIccidTail:      Str(d.SimIccidTail),
		ModuleFw:          Str(d.ModuleFw),
	}
}

type DeviceBinding struct {
	ID                   string
	UserID               string
	DeviceAssetID        string
	Role                 string
	Status               string
	Permission           string
	BoundAt              time.Time
	UnboundAt            *time.Time
	BindSource           string
	AuthorizationRevision int64
}

type CommandRecord struct {
	ID               string
	UserID           *string
	DeviceAssetID    string
	Method           string
	Params           json.RawMessage
	ClientRequestID  string
	MessageID        *string
	Status           string
	Message          *string
	SubmittedAt      time.Time
	PublishedAt      *time.Time
	AcknowledgedAt   *time.Time
	FinishedAt       *time.Time
	DeviceTime       *string
	Response         json.RawMessage
	AckDeadline      *time.Time
	UpdatedAt        time.Time
}

type GlobalSettings struct {
	LocationIntervalSeconds    int64
	HeartbeatIntervalSeconds   int64
	CommandAckTimeoutSeconds   int64
	ShareLimit                 int64
	Revision                  int64
	UpdatedAt                 time.Time
}

type AuditLog struct {
	ID             string
	ActorType      string
	ActorID        *string
	UserID         *string
	DeviceAssetID  *string
	Action         string
	Result         string
	Message        *string
	Payload        json.RawMessage
	CreatedAt      time.Time
}

func Str(p *string) string {
	if p == nil {
		return ""
	}
	return *p
}

func rawJSON(b []byte) json.RawMessage {
	if len(b) == 0 {
		return json.RawMessage("{}")
	}
	return json.RawMessage(b)
}
