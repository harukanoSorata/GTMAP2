package store

import (
	"context"
	"errors"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
)

const deviceColumns = `id, product_type, product_model, display_name, factory_serial, module_imei, module_sn,
module_model, module_model_detail, module_model_raw, module_fw, sim_iccid_full, sim_iccid_head, sim_iccid_tail,
sim_iccid_masked, mqtt_username, bind_code, bind_code_status, binding_status, production_status,
last_valid_lat, last_valid_lon, last_valid_location_at, last_message_at, online_status, online_reason,
presence_deadline, config_revision, config_applied_revision, config_last_error, first_registered_at,
last_registered_at, remark, created_at, updated_at`

type rowScanner interface {
	Scan(dest ...any) error
}

func prefixCols(alias, cols string) string {
	parts := strings.Split(cols, ",")
	for i, p := range parts {
		parts[i] = alias + "." + strings.TrimSpace(p)
	}
	return strings.Join(parts, ", ")
}

func scanDevice(row rowScanner, extra ...any) (DeviceAsset, error) {
	var d DeviceAsset
	dest := []any{
		&d.ID, &d.ProductType, &d.ProductModel, &d.DisplayName, &d.FactorySerial,
		&d.ModuleIMEI, &d.ModuleSN, &d.ModuleModel, &d.ModuleModelDetail, &d.ModuleModelRaw,
		&d.ModuleFw, &d.SimIccidFull, &d.SimIccidHead, &d.SimIccidTail, &d.SimIccidMasked,
		&d.MqttUsername, &d.BindCode, &d.BindCodeStatus, &d.BindingStatus, &d.ProductionStatus,
		&d.LastValidLat, &d.LastValidLon, &d.LastValidLocationAt, &d.LastMessageAt,
		&d.OnlineStatus, &d.OnlineReason, &d.PresenceDeadline, &d.ConfigRevision,
		&d.ConfigAppliedRevision, &d.ConfigLastError, &d.FirstRegisteredAt, &d.LastRegisteredAt,
		&d.Remark, &d.CreatedAt, &d.UpdatedAt,
	}
	dest = append(dest, extra...)
	err := row.Scan(dest...)
	return d, err
}

func notFound(err error) bool { return errors.Is(err, pgx.ErrNoRows) }

func (s *Store) FindDeviceByID(ctx context.Context, id string) (DeviceAsset, error) {
	row := s.pool.QueryRow(ctx, `select `+deviceColumns+` from device_assets where id = $1::uuid`, id)
	d, err := scanDevice(row)
	if notFound(err) {
		return DeviceAsset{}, ErrNotFound
	}
	return d, err
}

func (s *Store) FindDeviceBySN(ctx context.Context, sn string) (DeviceAsset, error) {
	row := s.pool.QueryRow(ctx, `select `+deviceColumns+` from device_assets where module_sn = $1`, sn)
	d, err := scanDevice(row)
	if notFound(err) {
		return DeviceAsset{}, ErrNotFound
	}
	return d, err
}

func (s *Store) FindDeviceByIMEI(ctx context.Context, imei string) (DeviceAsset, error) {
	row := s.pool.QueryRow(ctx, `select `+deviceColumns+` from device_assets where module_imei = $1`, imei)
	d, err := scanDevice(row)
	if notFound(err) {
		return DeviceAsset{}, ErrNotFound
	}
	return d, err
}

func (s *Store) FindDeviceByBindCode(ctx context.Context, code string) (DeviceAsset, error) {
	row := s.pool.QueryRow(ctx, `select `+deviceColumns+` from device_assets where bind_code = $1`, code)
	d, err := scanDevice(row)
	if notFound(err) {
		return DeviceAsset{}, ErrNotFound
	}
	return d, err
}

func (s *Store) FindDeviceByMQTTUsername(ctx context.Context, username string) (DeviceAsset, error) {
	row := s.pool.QueryRow(ctx, `select `+deviceColumns+` from device_assets where mqtt_username = $1`, username)
	d, err := scanDevice(row)
	if notFound(err) {
		return DeviceAsset{}, ErrNotFound
	}
	return d, err
}

func (s *Store) CreateDeviceAsset(ctx context.Context, d DeviceAsset) (DeviceAsset, error) {
	row := s.pool.QueryRow(ctx, `
		insert into device_assets (
			product_type, product_model, display_name, factory_serial, module_imei, module_sn,
			module_model, module_model_detail, module_model_raw, module_fw, sim_iccid_full, sim_iccid_head,
			sim_iccid_tail, sim_iccid_masked, mqtt_username, bind_code, bind_code_status, binding_status,
			production_status, first_registered_at, last_registered_at, remark
		) values (
			$1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,$19,now(),now(),$20
		)
		returning `+deviceColumns,
		d.ProductType, d.ProductModel, d.DisplayName, d.FactorySerial, d.ModuleIMEI, d.ModuleSN,
		d.ModuleModel, d.ModuleModelDetail, d.ModuleModelRaw, d.ModuleFw, d.SimIccidFull, d.SimIccidHead,
		d.SimIccidTail, d.SimIccidMasked, d.MqttUsername, d.BindCode, d.BindCodeStatus, d.BindingStatus,
		d.ProductionStatus, d.Remark,
	)
	out, err := scanDevice(row)
	if err != nil {
		return DeviceAsset{}, err
	}
	return out, nil
}

func (s *Store) UpdateDeviceIdentity(ctx context.Context, id string, d DeviceAsset) (DeviceAsset, error) {
	row := s.pool.QueryRow(ctx, `
		update device_assets set
			product_model = $2, display_name = $3, module_imei = $4, module_model = $5,
			module_model_detail = $6, module_model_raw = $7, module_fw = $8,
			sim_iccid_full = $9, sim_iccid_head = $10, sim_iccid_tail = $11, sim_iccid_masked = $12,
			last_registered_at = now(), updated_at = now()
		where id = $1::uuid
		returning `+deviceColumns,
		id, d.ProductModel, d.DisplayName, d.ModuleIMEI, d.ModuleModel, d.ModuleModelDetail,
		d.ModuleModelRaw, d.ModuleFw, d.SimIccidFull, d.SimIccidHead, d.SimIccidTail, d.SimIccidMasked,
	)
	out, err := scanDevice(row)
	if notFound(err) {
		return DeviceAsset{}, ErrNotFound
	}
	return out, err
}

type BoundDeviceRow struct {
	DeviceAsset
	Role       string
	Permission string
}

func (s *Store) ListDevicesForUser(ctx context.Context, userID string) ([]BoundDeviceRow, error) {
	rows, err := s.pool.Query(ctx, `
		select `+prefixCols("a", deviceColumns)+`, b.role, b.permission
		from device_assets a
		join device_bindings b on b.device_asset_id = a.id
		where b.user_id = $1::uuid and b.status = 'active'
		order by b.bound_at desc`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]BoundDeviceRow, 0)
	for rows.Next() {
		var r BoundDeviceRow
		d, err := scanDevice(rows, &r.Role, &r.Permission)
		if err != nil {
			return nil, err
		}
		r.DeviceAsset = d
		out = append(out, r)
	}
	return out, rows.Err()
}

func (s *Store) ListAllDevices(ctx context.Context, search, bindingStatus string, limit, offset int) ([]DeviceAsset, int, error) {
	where := " where true"
	args := []any{}
	if search != "" {
		where += " and (display_name ilike $1 or module_sn ilike $1 or module_imei ilike $1)"
		args = append(args, "%"+search+"%")
	}
	if bindingStatus != "" {
		args = append(args, bindingStatus)
		where += " and binding_status = $" + itoa(len(args))
	}
	var total int
	if err := s.pool.QueryRow(ctx, `select count(*) from device_assets`+where, args...).Scan(&total); err != nil {
		return nil, 0, err
	}
	if limit <= 0 {
		limit = 50
	}
	if limit > 200 {
		limit = 200
	}
	query := `select ` + deviceColumns + ` from device_assets` + where + ` order by created_at desc limit ` + itoa(limit) + ` offset ` + itoa(offset)
	rows, err := s.pool.Query(ctx, query, args...)
	if err != nil {
		return nil, 0, err
	}
	defer rows.Close()
	out := make([]DeviceAsset, 0)
	for rows.Next() {
		d, err := scanDevice(rows)
		if err != nil {
			return nil, 0, err
		}
		out = append(out, d)
	}
	return out, total, rows.Err()
}

func (s *Store) UpdateDeviceLocation(ctx context.Context, id string, lat, lon float64, at time.Time) error {
	_, err := s.pool.Exec(ctx, `
		update device_assets set last_valid_lat = $2, last_valid_lon = $3, last_valid_location_at = $4, updated_at = now()
		where id = $1::uuid`, id, lat, lon, at)
	return err
}

func (s *Store) TouchDeviceMessage(ctx context.Context, id string, deadline time.Time) error {
	_, err := s.pool.Exec(ctx, `
		update device_assets set last_message_at = now(), presence_deadline = $2,
			online_status = case when $2 > now() then 'online' else 'offline' end,
			online_reason = 'message_received', updated_at = now()
		where id = $1::uuid`, id, deadline)
	return err
}

func (s *Store) SetDeviceOnline(ctx context.Context, id string, online bool, reason string) error {
	status := "offline"
	if online {
		status = "online"
	}
	_, err := s.pool.Exec(ctx, `
		update device_assets set online_status = $2, online_reason = $3, updated_at = now() where id = $1::uuid`,
		id, status, reason)
	return err
}

func (s *Store) SetDeviceBindingStatus(ctx context.Context, id, status string) error {
	_, err := s.pool.Exec(ctx, `update device_assets set binding_status = $2, updated_at = now() where id = $1::uuid`, id, status)
	return err
}

func (s *Store) UpdateDeviceLifecycle(ctx context.Context, id, status, remark string) error {
	_, err := s.pool.Exec(ctx, `update device_assets set production_status = $2, remark = $3, updated_at = now() where id = $1::uuid`, id, status, remark)
	return err
}

func (s *Store) MarkDeviceBound(ctx context.Context, id, displayName string) error {
	_, err := s.pool.Exec(ctx, `
		update device_assets set binding_status = 'bound', bind_code_status = 'used', display_name = $2, updated_at = now()
		where id = $1::uuid`, id, displayName)
	return err
}

func (s *Store) MarkDeviceUnbound(ctx context.Context, id string) error {
	_, err := s.pool.Exec(ctx, `update device_assets set binding_status = 'waiting_bind', display_name = coalesce(module_sn, id::text), updated_at = now() where id = $1::uuid`, id)
	return err
}