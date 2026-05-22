# ESP32 OTA Pseudocode Plan

## Purpose

This file is a pseudocode-oriented implementation note for the future ESP32 OTA project.

Current constraint:

- Do **not** modify the old ESP32 codebase now
- Android App side is being prepared first
- The new ESP32 project has not been synced by teammates yet

So this document is intentionally written as:

- architecture outline
- module split
- protocol sketch
- pseudocode only

It is meant to be handed to the new ESP32-side project later.

## Product Targets

The OTA system should support:

- Wi-Fi OTA as the main high-speed path
- BLE OTA as the fallback / rescue path
- switching between Wi-Fi and BLE during one OTA session
- rollback on bad first boot
- Android App downloads firmware once, then transmits locally
- BLE OTA should work **without requiring the old hotspot pairing flow**

Important clarification:

- “无需配对” here means no need to redo the old hotspot provisioning process
- It does **not** necessarily mean skipping the BLE connection itself
- The OTA BLE service can be exposed as an independent GATT service
- Bonding can be optional in V1

## Recommended Module Split

Suggested ESP32-side modules:

```text
ota_manager.c / .h
ota_session_store.c / .h
ota_writer.c / .h
ota_transport_wifi.c / .h
ota_transport_ble.c / .h
ota_proto.h
ota_boot_check.c / .h
```

Responsibility split:

- `ota_manager`
  - global state machine
  - accepts BEGIN / DATA / END / ABORT / QUERY_RESUME
  - coordinates Wi-Fi and BLE transports
- `ota_session_store`
  - saves session metadata and current offset
  - supports resume after transport switch
- `ota_writer`
  - wraps `esp_ota_begin`, `esp_ota_write`, `esp_ota_end`, `esp_ota_set_boot_partition`
  - optionally wraps `esp_ota_resume`
- `ota_transport_wifi`
  - local TCP OTA receiver
  - large-file primary transport
- `ota_transport_ble`
  - BLE GATT OTA receiver
  - no hotspot reprovisioning required
- `ota_boot_check`
  - first-boot validation
  - confirm new app or rollback

## Required ESP-IDF Foundation

Before coding OTA logic, the new ESP32 project must first be moved to an OTA partition layout.

Required:

- `otadata`
- `ota_0`
- `ota_1`
- rollback enabled

Suggested config:

```text
CONFIG_BOOTLOADER_APP_ROLLBACK_ENABLE=y
```

Pseudocode:

```c
void app_main(void) {
    init_nvs();
    ota_boot_check_run();
    system_init();
    ota_manager_init();
    wifi_ota_server_init();
    ble_ota_service_init();
    start_normal_runtime();
}
```

## OTA State Machine

Suggested states:

```text
IDLE
PRECHECK
SESSION_READY
RECEIVING
VERIFYING
SET_BOOT
REBOOT_PENDING
FIRST_BOOT_CHECK
CONFIRMED
ROLLED_BACK
ERROR
```

Pseudocode:

```c
switch (ota_state) {
case IDLE:
    wait_for_begin();
    break;
case PRECHECK:
    validate_package_meta();
    choose_target_partition();
    break;
case SESSION_READY:
    begin_ota_writer();
    break;
case RECEIVING:
    receive_and_write_chunks();
    break;
case VERIFYING:
    finalize_and_validate_image();
    break;
case SET_BOOT:
    set_next_boot_partition();
    break;
case REBOOT_PENDING:
    reboot_device();
    break;
case FIRST_BOOT_CHECK:
    validate_runtime_minimums();
    break;
default:
    break;
}
```

## Session Metadata

Each OTA session should persist:

```text
session_id
target_partition
transport_type
firmware_version_code
file_size
file_sha256
written_offset
last_activity_ms
state
```

Suggested struct:

```c
typedef struct {
    char session_id[48];
    uint32_t version_code;
    uint32_t file_size;
    char file_sha256[65];
    esp_partition_subtype_t target_subtype;
    uint32_t written_offset;
    uint8_t transport_type;   // WIFI or BLE
    uint8_t state;
} ota_session_info_t;
```

## OTA Protocol Sketch

The two transports should share one logical protocol.

Commands:

- `BEGIN`
- `DATA`
- `END`
- `ABORT`
- `QUERY_RESUME`
- `QUERY_STATUS`

Suggested BEGIN payload:

```text
session_id
product_id
board
version_code
file_size
sha256
chunk_size
transport
```

Suggested DATA payload:

```text
session_id
offset
payload_len
crc32
payload
```

Suggested QUERY_RESUME response:

```text
session_id
accepted
current_offset
target_partition
expected_sha256
```

## ota_manager Pseudocode

```c
bool ota_manager_begin(const ota_begin_request_t *req) {
    if (!ota_precheck(req)) {
        return false;
    }

    ota_session_info_t session = {0};
    copy_session_meta(&session, req);
    session.target_subtype = ota_select_target_partition();
    session.written_offset = 0;
    session.state = OTA_SESSION_READY;

    ota_session_store_save(&session);

    if (!ota_writer_begin(session.target_subtype, req->file_size)) {
        session.state = OTA_ERROR;
        ota_session_store_save(&session);
        return false;
    }

    session.state = OTA_RECEIVING;
    ota_session_store_save(&session);
    return true;
}

bool ota_manager_write_chunk(const ota_data_packet_t *packet) {
    ota_session_info_t session;
    if (!ota_session_store_load(&session)) {
        return false;
    }

    if (!session_matches(packet, &session)) {
        return false;
    }

    if (packet->offset != session.written_offset) {
        return false;
    }

    if (!crc_ok(packet)) {
        return false;
    }

    if (!ota_writer_write(packet->payload, packet->payload_len)) {
        session.state = OTA_ERROR;
        ota_session_store_save(&session);
        return false;
    }

    session.written_offset += packet->payload_len;

    if ((session.written_offset % (32 * 1024)) == 0) {
        ota_session_store_save(&session);
    }

    return true;
}

bool ota_manager_finish(void) {
    ota_session_info_t session;
    ota_session_store_load(&session);

    session.state = OTA_VERIFYING;
    ota_session_store_save(&session);

    if (!ota_writer_end()) {
        session.state = OTA_ERROR;
        ota_session_store_save(&session);
        return false;
    }

    if (!ota_writer_set_boot_partition()) {
        session.state = OTA_ERROR;
        ota_session_store_save(&session);
        return false;
    }

    session.state = OTA_REBOOT_PENDING;
    ota_session_store_save(&session);
    return true;
}
```

## Wi-Fi OTA Pseudocode

Recommended V1 transport:

- local TCP server
- App pushes firmware over the already known local link

Pseudocode:

```c
void wifi_ota_server_task(void *arg) {
    int server = tcp_listen(OTA_WIFI_PORT);
    while (1) {
        int client = tcp_accept(server);
        if (client < 0) {
            continue;
        }

        while (client_alive(client)) {
            ota_frame_t frame;
            if (!recv_ota_frame(client, &frame)) {
                break;
            }

            handle_ota_frame(frame, OTA_TRANSPORT_WIFI);
        }

        close(client);
    }
}
```

Wi-Fi timeout handling:

```c
if (no_valid_data_for(8000_ms)) {
    session.state = OTA_WAITING_RESUME;
    ota_session_store_save(&session);
    close_wifi_client();
}
```

## BLE OTA Pseudocode

Recommended V1 shape:

- independent OTA GATT service
- one control characteristic
- one data characteristic
- optional notify characteristic

Suggested service layout:

```text
OTA Service
  - OTA Control Characteristic (write)
  - OTA Data Characteristic (write / write_no_rsp)
  - OTA Status Characteristic (notify, optional)
```

Important:

- This BLE OTA path should be independent of the old hotspot credential provisioning flow
- The user does not need to re-run the hotspot pairing UI before BLE OTA
- The App only needs a known BLE target MAC / device identity

Pseudocode:

```c
void ble_ota_service_init(void) {
    register_ota_control_characteristic();
    register_ota_data_characteristic();
    register_ota_status_characteristic();
    start_ble_advertising("GT-OTA");
}

int ota_control_write_handler(const uint8_t *data, size_t len) {
    ota_command_t cmd = decode_control_command(data, len);
    return ota_manager_handle_command(&cmd, OTA_TRANSPORT_BLE);
}

int ota_data_write_handler(const uint8_t *data, size_t len) {
    ota_fragment_t fragment = decode_ble_fragment(data, len);
    ota_reassembler_push(fragment);

    if (ota_reassembler_has_full_chunk()) {
        ota_data_packet_t packet;
        ota_reassembler_pop_chunk(&packet);
        ota_manager_write_chunk(&packet);
    }

    return 0;
}
```

BLE transport notes:

- BLE packet size is smaller than Wi-Fi
- App should fragment a logical chunk into smaller BLE payloads
- ESP32 should reassemble fragments before giving them to `ota_manager`

## No-Pairing BLE OTA Strategy

The intended App-side behavior is:

- if Wi-Fi path is unavailable
- and the App still knows one remembered BLE device
- it can build an OTA plan directly for BLE
- without re-running hotspot setup

Recommended ESP32-side support:

- expose OTA service whenever device is in idle / maintenance-capable mode
- optionally advertise a dedicated OTA name or service UUID
- accept OTA connection from App without requiring the previous hotspot provisioning session

Pseudocode:

```c
bool ble_ota_is_allowed(void) {
    if (device_is_in_critical_runtime()) {
        return false;
    }
    return true;
}

void maybe_start_ble_ota_advertising(void) {
    if (ble_ota_is_allowed()) {
        start_ble_advertising("GT-OTA");
    }
}
```

V1 recommendation:

- no mandatory bonding
- use application-layer session verification instead
- product_id / board / sha256 / session_id must still be validated

## Transport Switching Pseudocode

Wi-Fi -> BLE:

```c
if (wifi_transfer_timeout()) {
    session.state = OTA_WAITING_RESUME;
    session.transport_type = OTA_TRANSPORT_BLE;
    ota_session_store_save(&session);
}
```

BLE -> Wi-Fi:

```c
if (ble_disconnected_mid_transfer()) {
    session.state = OTA_WAITING_RESUME;
    session.transport_type = OTA_TRANSPORT_WIFI;
    ota_session_store_save(&session);
}
```

Resume handling:

```c
bool ota_manager_query_resume(ota_resume_response_t *resp) {
    ota_session_info_t session;
    if (!ota_session_store_load(&session)) {
        return false;
    }

    resp->accepted = true;
    copy(resp->session_id, session.session_id);
    resp->current_offset = session.written_offset;
    resp->target_partition = session.target_subtype;
    copy(resp->expected_sha256, session.file_sha256);
    return true;
}
```

## ota_writer Pseudocode

```c
bool ota_writer_begin(esp_partition_subtype_t subtype, uint32_t file_size) {
    const esp_partition_t *part = find_partition_by_subtype(subtype);
    if (!part) return false;
    return esp_ota_begin(part, file_size, &s_ota_handle) == ESP_OK;
}

bool ota_writer_write(const uint8_t *data, size_t len) {
    return esp_ota_write(s_ota_handle, data, len) == ESP_OK;
}

bool ota_writer_end(void) {
    return esp_ota_end(s_ota_handle) == ESP_OK;
}

bool ota_writer_set_boot_partition(void) {
    return esp_ota_set_boot_partition(s_target_partition) == ESP_OK;
}
```

If the new project wants resume support:

```c
bool ota_writer_resume(const esp_partition_t *part, size_t offset) {
    return esp_ota_resume(part, 0, offset, &s_ota_handle) == ESP_OK;
}
```

## First-Boot Check and Rollback

On first boot into the new app:

- initialize NVS
- initialize display
- initialize Wi-Fi and BLE stack
- ensure core tasks start successfully
- if all good, confirm new app
- if not, rollback

Pseudocode:

```c
void ota_boot_check_run(void) {
    if (!esp_ota_img_pending_verify()) {
        return;
    }

    bool ok = true;
    ok &= nvs_init_ok();
    ok &= display_init_ok();
    ok &= wifi_stack_init_ok();
    ok &= ble_stack_init_ok();
    ok &= main_tasks_start_ok();

    if (ok) {
        esp_ota_mark_app_valid_cancel_rollback();
        ota_session_store_clear();
    } else {
        esp_ota_mark_app_invalid_rollback_and_reboot();
    }
}
```

## Android App Integration Expectation

The App side is already being prepared to do:

- paste remote manifest URL and auto-cache firmware
- import local firmware file
- generate Wi-Fi / BLE transport plan
- support BLE-only plan without hotspot reprovisioning

So the future ESP32 project should expose:

- one Wi-Fi OTA receiver
- one BLE OTA GATT service
- one resume query
- one simple progress/status response path

Minimum App-facing commands expected:

```text
BEGIN
DATA
END
ABORT
QUERY_RESUME
QUERY_STATUS
```

## V1 Recommended Delivery Order

1. add OTA partition table
2. enable rollback
3. implement `ota_writer`
4. implement `ota_manager`
5. implement Wi-Fi OTA receiver
6. verify one full OTA
7. implement BLE OTA service
8. verify BLE-only OTA without hotspot reprovisioning
9. verify Wi-Fi <-> BLE resume switching

## Testing Checklist

- Wi-Fi full OTA success
- BLE full OTA success
- Wi-Fi broken in middle, resume over BLE
- BLE broken in middle, resume over Wi-Fi
- corrupted SHA-256 rejected
- oversized file rejected
- wrong product_id rejected
- first boot failure triggers rollback
- rollback returns old firmware correctly

## Notes

This file is intentionally pseudocode-only.

It should **not** be used to patch the current old ESP32 project directly.

When the new ESP32 OTA project is synced, this file should be used as the implementation handoff baseline.
