package store

import (
	"context"
	"errors"

	"github.com/jackc/pgx/v5"
)

var ErrNotFound = errors.New("record not found")

// App users

func (s *Store) CreateUser(ctx context.Context, username, phone, passwordHash string) (AppUser, error) {
	var u AppUser
	err := s.pool.QueryRow(ctx,
		`insert into app_users (username, phone, password_hash)
		 values ($1, $2, $3)
		 returning id, username, phone, password_hash, status, token_version, registered_at, last_login_at, created_at, updated_at`,
		username, phone, passwordHash,
	).Scan(&u.ID, &u.Username, &u.Phone, &u.PasswordHash, &u.Status, &u.TokenVersion, &u.RegisteredAt, &u.LastLoginAt, &u.CreatedAt, &u.UpdatedAt)
	if err != nil {
		return AppUser{}, err
	}
	return u, nil
}

func (s *Store) FindUserByLogin(ctx context.Context, login string) (AppUser, error) {
	var u AppUser
	err := s.pool.QueryRow(ctx,
		`select id, username, phone, password_hash, status, token_version, registered_at, last_login_at, created_at, updated_at
		 from app_users where (username = $1 or phone = $1) and status = 'active'`,
		login,
	).Scan(&u.ID, &u.Username, &u.Phone, &u.PasswordHash, &u.Status, &u.TokenVersion, &u.RegisteredAt, &u.LastLoginAt, &u.CreatedAt, &u.UpdatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return AppUser{}, ErrNotFound
	}
	if err != nil {
		return AppUser{}, err
	}
	return u, nil
}

func (s *Store) FindUserByID(ctx context.Context, id string) (AppUser, error) {
	var u AppUser
	err := s.pool.QueryRow(ctx,
		`select id, username, phone, password_hash, status, token_version, registered_at, last_login_at, created_at, updated_at
		 from app_users where id = $1::uuid`,
		id,
	).Scan(&u.ID, &u.Username, &u.Phone, &u.PasswordHash, &u.Status, &u.TokenVersion, &u.RegisteredAt, &u.LastLoginAt, &u.CreatedAt, &u.UpdatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return AppUser{}, ErrNotFound
	}
	if err != nil {
		return AppUser{}, err
	}
	return u, nil
}

func (s *Store) FindUserByPhone(ctx context.Context, phone string) (AppUser, error) {
	var u AppUser
	err := s.pool.QueryRow(ctx,
		`select id, username, phone, password_hash, status, token_version, registered_at, last_login_at, created_at, updated_at
		 from app_users where phone = $1 and status = 'active'`,
		phone,
	).Scan(&u.ID, &u.Username, &u.Phone, &u.PasswordHash, &u.Status, &u.TokenVersion, &u.RegisteredAt, &u.LastLoginAt, &u.CreatedAt, &u.UpdatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return AppUser{}, ErrNotFound
	}
	if err != nil {
		return AppUser{}, err
	}
	return u, nil
}
func (s *Store) FindUserByUsernameOrPhone(ctx context.Context, username, phone string) (AppUser, error) {
	var u AppUser
	err := s.pool.QueryRow(ctx,
		`select id, username, phone, password_hash, status, token_version, registered_at, last_login_at, created_at, updated_at
		 from app_users where username = $1 or phone = $2`,
		username, phone,
	).Scan(&u.ID, &u.Username, &u.Phone, &u.PasswordHash, &u.Status, &u.TokenVersion, &u.RegisteredAt, &u.LastLoginAt, &u.CreatedAt, &u.UpdatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return AppUser{}, ErrNotFound
	}
	if err != nil {
		return AppUser{}, err
	}
	return u, nil
}

func (s *Store) TouchUserLogin(ctx context.Context, id string) error {
	_, err := s.pool.Exec(ctx, `update app_users set last_login_at = now(), updated_at = now() where id = $1::uuid`, id)
	return err
}

func (s *Store) BumpUserTokenVersion(ctx context.Context, id string) error {
	_, err := s.pool.Exec(ctx, `update app_users set token_version = token_version + 1, updated_at = now() where id = $1::uuid`, id)
	return err
}

type ListUsersFilter struct {
	Search string
	Limit  int
	Offset int
}

type ListUsersRow struct {
	AppUser
	OwnedDeviceCount  int
	SharedDeviceCount int
}

func (s *Store) ListUsers(ctx context.Context, f ListUsersFilter) ([]ListUsersRow, int, error) {
	where := " where true"
	args := []any{}
	if f.Search != "" {
		where += " and (u.username ilike $1 or u.phone like $1)"
		args = append(args, "%"+f.Search+"%")
	}
	var total int
	if err := s.pool.QueryRow(ctx, `select count(*) from app_users u`+where, args...).Scan(&total); err != nil {
		return nil, 0, err
	}
	query := `select u.id, u.username, u.phone, u.password_hash, u.status, u.token_version, u.registered_at, u.last_login_at, u.created_at, u.updated_at,
		(select count(*) from device_bindings b where b.user_id = u.id and b.role = 'owner' and b.status = 'active') as owned,
		(select count(*) from device_bindings b where b.user_id = u.id and b.role = 'shared' and b.status = 'active') as shared
		from app_users u` + where + ` order by u.created_at desc`
	limit := f.Limit
	if limit <= 0 {
		limit = 50
	}
	if limit > 200 {
		limit = 200
	}
	query += " limit " + itoa(limit) + " offset " + itoa(f.Offset)
	rows, err := s.pool.Query(ctx, query, args...)
	if err != nil {
		return nil, 0, err
	}
	defer rows.Close()
	out := make([]ListUsersRow, 0)
	for rows.Next() {
		var r ListUsersRow
		if err := rows.Scan(&r.ID, &r.Username, &r.Phone, &r.PasswordHash, &r.Status, &r.TokenVersion, &r.RegisteredAt, &r.LastLoginAt, &r.CreatedAt, &r.UpdatedAt, &r.OwnedDeviceCount, &r.SharedDeviceCount); err != nil {
			return nil, 0, err
		}
		out = append(out, r)
	}
	return out, total, rows.Err()
}

func (s *Store) UpdateUserStatus(ctx context.Context, id, status string) error {
	_, err := s.pool.Exec(ctx, `update app_users set status = $2, updated_at = now() where id = $1::uuid`, id, status)
	return err
}

func (s *Store) UpdateUserPassword(ctx context.Context, id, passwordHash string) error {
	_, err := s.pool.Exec(ctx, `update app_users set password_hash = $2, token_version = token_version + 1, updated_at = now() where id = $1::uuid`, id, passwordHash)
	return err
}

func (s *Store) DeleteUser(ctx context.Context, id string) error {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)

	if _, err := tx.Exec(ctx, `delete from command_records where user_id = $1::uuid`, id); err != nil {
		return err
	}
	if _, err := tx.Exec(ctx, `delete from device_bindings where user_id = $1::uuid`, id); err != nil {
		return err
	}
	if _, err := tx.Exec(ctx, `delete from app_users where id = $1::uuid`, id); err != nil {
		return err
	}
	return tx.Commit(ctx)
}

// Admin users

func (s *Store) CountAdmins(ctx context.Context) (int, error) {
	var n int
	err := s.pool.QueryRow(ctx, `select count(*) from admin_users`).Scan(&n)
	return n, err
}

func (s *Store) CreateAdmin(ctx context.Context, username, passwordHash, role string) (AdminUser, error) {
	var a AdminUser
	err := s.pool.QueryRow(ctx,
		`insert into admin_users (username, password_hash, role) values ($1, $2, $3)
		 returning id, username, password_hash, role, status, token_version`,
		username, passwordHash, role,
	).Scan(&a.ID, &a.Username, &a.PasswordHash, &a.Role, &a.Status, &a.TokenVersion)
	return a, err
}

func (s *Store) FindAdminByID(ctx context.Context, id string) (AdminUser, error) {
	var a AdminUser
	err := s.pool.QueryRow(ctx,
		`select id, username, password_hash, role, status, token_version from admin_users where id = $1::uuid and status = 'active'`,
		id,
	).Scan(&a.ID, &a.Username, &a.PasswordHash, &a.Role, &a.Status, &a.TokenVersion)
	if errors.Is(err, pgx.ErrNoRows) {
		return AdminUser{}, ErrNotFound
	}
	if err != nil {
		return AdminUser{}, err
	}
	return a, nil
}

func (s *Store) FindAdminByUsername(ctx context.Context, username string) (AdminUser, error) {
	var a AdminUser
	err := s.pool.QueryRow(ctx,
		`select id, username, password_hash, role, status, token_version from admin_users where username = $1 and status = 'active'`,
		username,
	).Scan(&a.ID, &a.Username, &a.PasswordHash, &a.Role, &a.Status, &a.TokenVersion)
	if errors.Is(err, pgx.ErrNoRows) {
		return AdminUser{}, ErrNotFound
	}
	if err != nil {
		return AdminUser{}, err
	}
	return a, nil
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	neg := n < 0
	if neg {
		n = -n
	}
	var b [20]byte
	i := len(b)
	for n > 0 {
		i--
		b[i] = byte('0' + n%10)
		n /= 10
	}
	if neg {
		i--
		b[i] = '-'
	}
	return string(b[i:])
}


