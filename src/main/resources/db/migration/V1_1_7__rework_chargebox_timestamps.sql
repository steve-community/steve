ALTER TABLE charge_box
    ADD COLUMN last_ws_pong_timestamp TIMESTAMP(6) NULL AFTER last_heartbeat_timestamp;

ALTER TABLE charge_box
    RENAME COLUMN last_heartbeat_timestamp TO last_ocpp_message_timestamp;
