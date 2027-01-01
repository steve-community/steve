-- Highest commandSequence dispatched to the station. Numbered below V1_1_7 so that upstream migrations still apply.
ALTER TABLE charge_box
    ADD COLUMN command_sequence BIGINT NULL;
