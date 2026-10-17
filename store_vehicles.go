package store

import (
	"context"
	"encoding/json"
	"fmt"
	"time"
)

type VehicleContainer struct {
	ID          string
	UserID      string
	DisplayCode string
	DisplayName *string
	ProfileKey  *string
	CreatedAt   time.Time
	UpdatedAt   time.Time
}

type VehicleModule struct {
	ID          string
	ContainerID string
	ModuleType  string
	HardwareKey string
	DisplayName *string
	ModelCode   *string
	Details     json.RawMessage
	CreatedAt   time.Time
	UpdatedAt   time.Time
}

const vehicleContainerColumns = `id, user_id, display_code, display_name, profile_key, created_at, updated_at`
const vehicleModuleColumns = `id, container_id, module_type, hardware_key, display_name, model_code, details, created_at, updated_at`

func scanVehicleContainer(row rowScanner) (VehicleContainer, error) {
	var c VehicleContainer
	err := row.Scan(&c.ID, &c.UserID, &c.DisplayCode, &c.DisplayName, &c.ProfileKey, &c.CreatedAt, &c.UpdatedAt)
	if err != nil {
		return VehicleContainer{}, err
	}
	return c, nil
}

func scanVehicleModule(row rowScanner) (VehicleModule, error) {
	var m VehicleModule
	var details []byte
	err := row.Scan(&m.ID, &m.ContainerID, &m.ModuleType, &m.HardwareKey, &m.DisplayName, &m.ModelCode, &details, &m.CreatedAt, &m.UpdatedAt)
	if err != nil {
		return VehicleModule{}, err
	}
	m.Details = rawJSON(details)
	return m, nil
}

func (s *Store) NextDisplayCode(ctx context.Context, userID string) (string, error) {
	var n int
	err := s.pool.QueryRow(ctx, `select count(*) from vehicle_containers where user_id = $1::uuid`, userID).Scan(&n)
	if err != nil {
		return "", err
	}
	for {
		n++
		code := fmt.Sprintf("A%02d", n)
		var exists bool
		if err := s.pool.QueryRow(ctx, `select exists(select 1 from vehicle_containers where user_id = $1::uuid and display_code = $2)`, userID, code).Scan(&exists); err != nil {
			return "", err
		}
		if !exists {
			return code, nil
		}
	}
}

func (s *Store) CreateContainer(ctx context.Context, userID, displayCode string, displayName, profileKey *string) (VehicleContainer, error) {
	row := s.pool.QueryRow(ctx, `insert into vehicle_containers (user_id, display_code, display_name, profile_key)
		values ($1::uuid, $2, $3, $4) returning `+vehicleContainerColumns, userID, displayCode, displayName, profileKey)
	c, err := scanVehicleContainer(row)
	if err != nil {
		return VehicleContainer{}, err
	}
	return c, nil
}

func (s *Store) UpdateContainer(ctx context.Context, id, userID string, displayName, profileKey *string) error {
	_, err := s.pool.Exec(ctx, `update vehicle_containers set display_name = $3, profile_key = $4, updated_at = now()
		where id = $1::uuid and user_id = $2::uuid`, id, userID, displayName, profileKey)
	return err
}

func (s *Store) FindContainer(ctx context.Context, id, userID string) (VehicleContainer, error) {
	row := s.pool.QueryRow(ctx, `select `+vehicleContainerColumns+` from vehicle_containers where id = $1::uuid and user_id = $2::uuid`, id, userID)
	c, err := scanVehicleContainer(row)
	if notFound(err) {
		return VehicleContainer{}, ErrNotFound
	}
	return c, err
}

func (s *Store) ListContainers(ctx context.Context, userID string) ([]VehicleContainer, error) {
	rows, err := s.pool.Query(ctx, `select `+vehicleContainerColumns+` from vehicle_containers where user_id = $1::uuid order by created_at asc`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]VehicleContainer, 0)
	for rows.Next() {
		c, err := scanVehicleContainer(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}

func (s *Store) ListModulesForUser(ctx context.Context, userID string) ([]VehicleModule, error) {
	rows, err := s.pool.Query(ctx, `select m.id, m.container_id, m.module_type, m.hardware_key, m.display_name, m.model_code, m.details, m.created_at, m.updated_at
		from vehicle_modules m join vehicle_containers c on c.id = m.container_id
		where c.user_id = $1::uuid order by m.created_at asc`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]VehicleModule, 0)
	for rows.Next() {
		m, err := scanVehicleModule(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, m)
	}
	return out, rows.Err()
}

func (s *Store) CreateModule(ctx context.Context, containerID, moduleType, hardwareKey string, displayName, modelCode *string, details json.RawMessage) (VehicleModule, error) {
	if len(details) == 0 {
		details = json.RawMessage(`{}`)
	}
	row := s.pool.QueryRow(ctx, `insert into vehicle_modules (container_id, module_type, hardware_key, display_name, model_code, details)
		values ($1::uuid, $2, $3, $4, $5, $6::jsonb) returning `+vehicleModuleColumns, containerID, moduleType, hardwareKey, displayName, modelCode, details)
	m, err := scanVehicleModule(row)
	if err != nil {
		return VehicleModule{}, err
	}
	return m, nil
}

func (s *Store) UpdateModule(ctx context.Context, id string, displayName, modelCode *string, details json.RawMessage) error {
	_, err := s.pool.Exec(ctx, `update vehicle_modules set display_name = $2, model_code = $3, details = $4::jsonb, updated_at = now() where id = $1::uuid`, id, displayName, modelCode, details)
	return err
}

func (s *Store) FindModule(ctx context.Context, id, userID string) (VehicleModule, error) {
	row := s.pool.QueryRow(ctx, `select m.id, m.container_id, m.module_type, m.hardware_key, m.display_name, m.model_code, m.details, m.created_at, m.updated_at
		from vehicle_modules m join vehicle_containers c on c.id = m.container_id
		where m.id = $1::uuid and c.user_id = $2::uuid`, id, userID)
	m, err := scanVehicleModule(row)
	if notFound(err) {
		return VehicleModule{}, ErrNotFound
	}
	return m, err
}

func (s *Store) FindModuleByHardwareKey(ctx context.Context, userID, hardwareKey string) (VehicleModule, error) {
	row := s.pool.QueryRow(ctx, `select m.id, m.container_id, m.module_type, m.hardware_key, m.display_name, m.model_code, m.details, m.created_at, m.updated_at
		from vehicle_modules m join vehicle_containers c on c.id = m.container_id
		where c.user_id = $1::uuid and upper(m.hardware_key) = upper($2)`, userID, hardwareKey)
	m, err := scanVehicleModule(row)
	if notFound(err) {
		return VehicleModule{}, ErrNotFound
	}
	return m, err
}

func (s *Store) DeleteModule(ctx context.Context, id, userID string) error {
	_, err := s.pool.Exec(ctx, `delete from vehicle_modules where id = $1::uuid and container_id in (select id from vehicle_containers where user_id = $2::uuid)`, id, userID)
	return err
}

func (s *Store) DeleteContainer(ctx context.Context, id, userID string) error {
	_, err := s.pool.Exec(ctx, `delete from vehicle_containers where id = $1::uuid and user_id = $2::uuid`, id, userID)
	return err
}