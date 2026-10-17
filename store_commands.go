package store

import (
	"context"
	"time"

)

func scanCommand(row rowScanner) (CommandRecord, error) {
	var c CommandRecord
	var paramsBytes, responseBytes []byte
	var userID *string
	err := row.Scan(
		&c.ID, &userID, &c.DeviceAssetID, &c.Method, &paramsBytes, &c.ClientRequestID,
		&c.MessageID, &c.Status, &c.Message, &c.SubmittedAt, &c.PublishedAt, &c.AcknowledgedAt,
		&c.FinishedAt, &c.DeviceTime, &responseBytes, &c.AckDeadline, &c.UpdatedAt,
	)
	if err != nil {
		return CommandRecord{}, err
	}
	c.UserID = userID
	c.Params = rawJSON(paramsBytes)
	c.Response = rawJSON(responseBytes)
	return c, nil
}

const commandColumns = `id, user_id, device_asset_id, method, params, client_request_id, message_id, status,
message, submitted_at, published_at, acknowledged_at, finished_at, device_time, response, ack_deadline, updated_at`

func (s *Store) CreateCommand(ctx context.Context, c CommandRecord) (CommandRecord, error) {
	row := s.pool.QueryRow(ctx, `
		insert into command_records (user_id, device_asset_id, method, params, client_request_id, status, message, ack_deadline)
		values ($1::uuid, $2::uuid, $3, $4::jsonb, $5, $6, $7, $8)
		returning `+commandColumns,
		c.UserID, c.DeviceAssetID, c.Method, string(c.Params), c.ClientRequestID, c.Status, c.Message, c.AckDeadline,
	)
	out, err := scanCommand(row)
	if err != nil {
		return CommandRecord{}, err
	}
	return out, nil
}

func (s *Store) GetCommand(ctx context.Context, id string) (CommandRecord, error) {
	row := s.pool.QueryRow(ctx, `select `+commandColumns+` from command_records where id = $1::uuid`, id)
	c, err := scanCommand(row)
	if notFound(err) {
		return CommandRecord{}, ErrNotFound
	}
	return c, err
}

func (s *Store) GetCommandForUser(ctx context.Context, userID, id string) (CommandRecord, error) {
	row := s.pool.QueryRow(ctx, `select `+commandColumns+` from command_records where id = $1::uuid and user_id = $2::uuid`, id, userID)
	c, err := scanCommand(row)
	if notFound(err) {
		return CommandRecord{}, ErrNotFound
	}
	return c, err
}

func (s *Store) GetCommandByMessageID(ctx context.Context, messageID string) (CommandRecord, error) {
	row := s.pool.QueryRow(ctx, `select `+commandColumns+` from command_records where message_id = $1`, messageID)
	c, err := scanCommand(row)
	if notFound(err) {
		return CommandRecord{}, ErrNotFound
	}
	return c, err
}

func (s *Store) MarkCommandPublished(ctx context.Context, id, messageID string, deadline time.Time) error {
	_, err := s.pool.Exec(ctx, `
		update command_records set status = 'published', message_id = $2, published_at = now(), ack_deadline = $3, updated_at = now()
		where id = $1::uuid`, id, messageID, deadline)
	return err
}

func (s *Store) MarkCommandAcknowledged(ctx context.Context, id string) error {
	_, err := s.pool.Exec(ctx, `
		update command_records set status = 'acknowledged', acknowledged_at = now(), updated_at = now()
		where id = $1::uuid`, id)
	return err
}

func (s *Store) FinishCommand(ctx context.Context, id, status, message, deviceTime string, response []byte) error {
	_, err := s.pool.Exec(ctx, `
		update command_records set status = $2, message = $3, device_time = $4, response = $5::jsonb,
			acknowledged_at = coalesce(acknowledged_at, now()), finished_at = now(), updated_at = now()
		where id = $1::uuid`, id, status, message, deviceTime, string(response))
	return err
}

func (s *Store) MarkCommandTimeout(ctx context.Context, id string) error {
	_, err := s.pool.Exec(ctx, `
		update command_records set status = 'timeout', message = coalesce(message, 'device did not acknowledge in time'),
			finished_at = now(), updated_at = now()
		where id = $1::uuid and status in ('submitted', 'published')`, id)
	return err
}

func (s *Store) MarkCommandOffline(ctx context.Context, id string) error {
	_, err := s.pool.Exec(ctx, `
		update command_records set status = 'offline', message = coalesce(message, 'device is offline'),
			finished_at = now(), updated_at = now()
		where id = $1::uuid and status in ('submitted', 'published')`, id)
	return err
}

func (s *Store) ListPendingCommands(ctx context.Context, limit int) ([]CommandRecord, error) {
	if limit <= 0 {
		limit = 500
	}
	rows, err := s.pool.Query(ctx, `
		select `+commandColumns+` from command_records
		where status in ('submitted', 'published') and ack_deadline is not null and ack_deadline < now()
		order by ack_deadline asc limit `+itoa(limit))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]CommandRecord, 0)
	for rows.Next() {
		c, err := scanCommand(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}

func (s *Store) ListPendingOfflineCommands(ctx context.Context, deviceID string) ([]CommandRecord, error) {
	rows, err := s.pool.Query(ctx, `
		select `+commandColumns+` from command_records
		where device_asset_id = $1::uuid and status in ('submitted', 'published')`, deviceID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]CommandRecord, 0)
	for rows.Next() {
		c, err := scanCommand(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}

func (s *Store) ListCommandsForDevice(ctx context.Context, deviceID string, limit int) ([]CommandRecord, error) {
	if limit <= 0 {
		limit = 100
	}
	rows, err := s.pool.Query(ctx, `
		select `+commandColumns+` from command_records where device_asset_id = $1::uuid
		order by submitted_at desc limit `+itoa(limit), deviceID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]CommandRecord, 0)
	for rows.Next() {
		c, err := scanCommand(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}
