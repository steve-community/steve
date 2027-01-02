/*
 * SteVe - SteckdosenVerwaltung - https://github.com/steve-community/steve
 * Copyright (C) 2013-2026 SteVe Community Team
 * All Rights Reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package de.rwth.idsg.steve.repository.impl;

import de.rwth.idsg.steve.repository.ReservationRepository;
import de.rwth.idsg.steve.repository.dto.InsertReservationParams;
import de.rwth.idsg.steve.repository.dto.InsertTransactionParams;
import de.rwth.idsg.steve.web.dto.ReservationQueryForm;
import jooq.steve.db.enums.EvseTopologySource;
import org.joda.time.DateTime;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static jooq.steve.db.tables.Evse.EVSE;
import static jooq.steve.db.tables.OcppTag.OCPP_TAG;
import static jooq.steve.db.tables.Reservation.RESERVATION;
import static jooq.steve.db.tables.TransactionStart.TRANSACTION_START;

/**
 * Created with assistance from GPT-5.3-Codex
 */
public class ReservationRepositoryImplIT extends AbstractRepositoryITBase {

    @Autowired
    private DSLContext dslContext;
    @Autowired
    private ReservationRepository repository;

    @BeforeEach
    public void setup() {
        resetDatabase(dslContext);
    }

    @Test
    public void getReservations() {
        var rows = assertNoDatabaseException(() -> repository.getReservations(new ReservationQueryForm()));
        Assertions.assertNotNull(rows);
    }

    @Test
    public void getActiveReservationIds() {
        var ids = assertNoDatabaseException(() -> repository.getActiveReservationIds(KNOWN_CHARGE_BOX_ID));
        Assertions.assertNotNull(ids);
    }

    @Test
    public void insert() {
        DateTime beforeInsert = DateTime.now();
        Integer id = assertNoDatabaseException(() -> repository.insert(insertReservationParams(1)));
        DateTime afterInsert = DateTime.now();
        Assertions.assertNotNull(id);

        var reservation = dslContext.select(RESERVATION.STATUS, RESERVATION.STATUS_TIMESTAMP)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne();
        Assertions.assertNotNull(reservation);
        Assertions.assertEquals("WAITING", reservation.value1());
        Assertions.assertFalse(reservation.value2().isBefore(beforeInsert));
        Assertions.assertFalse(reservation.value2().isAfter(afterInsert));
    }

    @Test
    public void delete() {
        Integer id = repository.insert(insertReservationParams(1));
        assertNoDatabaseException(() -> repository.delete(id));

        Integer count = dslContext.selectCount()
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne(0, int.class);
        Assertions.assertEquals(0, count);
    }

    @Test
    public void accepted() {
        Integer id = repository.insert(insertReservationParams(1));
        DateTime waitingTimestamp = getStatusTimestamp(id);
        waitForTimestampTick();

        assertNoDatabaseException(() -> repository.accepted(id));

        var reservation = dslContext.select(RESERVATION.STATUS, RESERVATION.STATUS_TIMESTAMP)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne();
        Assertions.assertNotNull(reservation);
        Assertions.assertEquals("ACCEPTED", reservation.value1());
        Assertions.assertTrue(reservation.value2().isAfter(waitingTimestamp));

        DateTime acceptedTimestamp = reservation.value2();
        waitForTimestampTick();
        repository.accepted(id);

        Assertions.assertEquals(acceptedTimestamp, getStatusTimestamp(id));
    }

    @Test
    public void cancelled() {
        Integer id = repository.insert(insertReservationParams(1));
        repository.accepted(id);
        DateTime acceptedTimestamp = getStatusTimestamp(id);
        waitForTimestampTick();

        assertNoDatabaseException(() -> repository.cancelled(id));

        var reservation = dslContext.select(RESERVATION.STATUS, RESERVATION.STATUS_TIMESTAMP)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne();
        Assertions.assertNotNull(reservation);
        Assertions.assertEquals("CANCELLED", reservation.value1());
        Assertions.assertTrue(reservation.value2().isAfter(acceptedTimestamp));
    }

    @Test
    public void used() {
        useReservation(1, KNOWN_OCPP_TAG);
    }

    @Test
    public void used_chargePointWideReservationOnConnectorZero() {
        dslContext.insertInto(EVSE)
            .set(EVSE.CHARGE_BOX_ID, KNOWN_CHARGE_BOX_ID)
            .set(EVSE.TOPOLOGY_SOURCE, EvseTopologySource.ocpp1)
            .set(EVSE.EVSE_ID, 0)
            .onDuplicateKeyIgnore()
            .execute();

        useReservation(0, KNOWN_OCPP_TAG);
    }

    @Test
    public void usedByParentIdTag() {
        String parentIdTag = KNOWN_OCPP_TAG + "_parent";

        dslContext.insertInto(OCPP_TAG)
            .set(OCPP_TAG.ID_TAG, parentIdTag)
            .onDuplicateKeyIgnore()
            .execute();

        dslContext.update(OCPP_TAG)
            .set(OCPP_TAG.PARENT_ID_TAG, parentIdTag)
            .where(OCPP_TAG.ID_TAG.eq(KNOWN_OCPP_TAG))
            .execute();

        useReservation(1, parentIdTag);
    }

    @Test
    public void usedBySiblingIdTag() {
        // The reservation is on one child tag, the transaction starts with a sibling child
        // tag: both share the same non-null parentIdTag (TC_053_CSMS).
        String parentIdTag = KNOWN_OCPP_TAG + "_parent";
        String siblingIdTag = KNOWN_OCPP_TAG + "_sibling";

        dslContext.insertInto(OCPP_TAG)
            .set(OCPP_TAG.ID_TAG, parentIdTag)
            .onDuplicateKeyIgnore()
            .execute();
        dslContext.insertInto(OCPP_TAG)
            .set(OCPP_TAG.ID_TAG, siblingIdTag)
            .onDuplicateKeyIgnore()
            .execute();

        dslContext.update(OCPP_TAG)
            .set(OCPP_TAG.PARENT_ID_TAG, parentIdTag)
            .where(OCPP_TAG.ID_TAG.eq(KNOWN_OCPP_TAG))
            .execute();
        dslContext.update(OCPP_TAG)
            .set(OCPP_TAG.PARENT_ID_TAG, parentIdTag)
            .where(OCPP_TAG.ID_TAG.eq(siblingIdTag))
            .execute();

        useReservation(1, KNOWN_OCPP_TAG, siblingIdTag);
    }

    @Test
    public void usedWhenChildStartsParentReservation() {
        // The reservation is on the parent tag, the transaction starts with one of its
        // children (TC_053_CSMS).
        String parentIdTag = KNOWN_OCPP_TAG + "_parent";

        dslContext.insertInto(OCPP_TAG)
            .set(OCPP_TAG.ID_TAG, parentIdTag)
            .onDuplicateKeyIgnore()
            .execute();

        dslContext.update(OCPP_TAG)
            .set(OCPP_TAG.PARENT_ID_TAG, parentIdTag)
            .where(OCPP_TAG.ID_TAG.eq(KNOWN_OCPP_TAG))
            .execute();

        useReservation(1, parentIdTag, KNOWN_OCPP_TAG);
    }

    @Test
    public void cancelActiveReservations() {
        Integer id = repository.insert(insertReservationParams(1));
        repository.accepted(id);
        DateTime acceptedTimestamp = getStatusTimestamp(id);
        waitForTimestampTick();

        assertNoDatabaseException(() -> repository.cancelActiveReservations(KNOWN_CHARGE_BOX_ID, 1));

        var reservation = dslContext.select(RESERVATION.STATUS, RESERVATION.STATUS_TIMESTAMP)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne();
        Assertions.assertNotNull(reservation);
        Assertions.assertEquals("CANCELLED", reservation.value1());
        Assertions.assertTrue(reservation.value2().isAfter(acceptedTimestamp));
    }

    @Test
    public void auditTimestamps() {
        Integer connectorPk = dslContext.select(EVSE.EVSE_PK)
            .from(EVSE)
            .where(EVSE.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .and(EVSE.TOPOLOGY_SOURCE.eq(EvseTopologySource.ocpp1))
            .and(EVSE.EVSE_ID.eq(1))
            .fetchOne(EVSE.EVSE_PK);

        Integer id = dslContext.insertInto(RESERVATION)
            .set(RESERVATION.EVSE_PK, connectorPk)
            .set(RESERVATION.ID_TAG, KNOWN_OCPP_TAG)
            .set(RESERVATION.STATUS, "WAITING")
            .returning(RESERVATION.RESERVATION_PK)
            .fetchOne()
            .getReservationPk();

        var before = dslContext.select(RESERVATION.CREATED_AT, RESERVATION.UPDATED_AT)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne();
        assertAuditTimestampsAreSet(before.value1(), before.value2());

        waitForTimestampTick();

        dslContext.update(RESERVATION)
            .set(RESERVATION.STATUS, "ACCEPTED")
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .execute();

        var after = dslContext.select(RESERVATION.CREATED_AT, RESERVATION.UPDATED_AT)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne();
        assertAuditTimestampsAfterUpdate(before.value1(), before.value2(), after.value1(), after.value2());
    }

    private void useReservation(int reservationConnectorId, String idTagFromTransaction) {
        useReservation(reservationConnectorId, KNOWN_OCPP_TAG, idTagFromTransaction);
    }

    private void useReservation(int reservationConnectorId, String reservationIdTag, String idTagFromTransaction) {
        Integer id = repository.insert(insertReservationParams(reservationConnectorId, reservationIdTag));
        repository.accepted(id);

        Integer connectorPk = dslContext.select(EVSE.EVSE_PK)
            .from(EVSE)
            .where(EVSE.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .and(EVSE.TOPOLOGY_SOURCE.eq(EvseTopologySource.ocpp1))
            .and(EVSE.EVSE_ID.eq(1))
            .fetchOne(EVSE.EVSE_PK);
        Assertions.assertNotNull(connectorPk);

        DateTime transactionStartTimestamp = DateTime.now().minusMinutes(1);
        Integer transactionPk = dslContext.insertInto(TRANSACTION_START)
            .set(TRANSACTION_START.EVSE_PK, connectorPk)
            .set(TRANSACTION_START.ID_TAG, idTagFromTransaction)
            .set(TRANSACTION_START.EVENT_TIMESTAMP, DateTime.now())
            .set(TRANSACTION_START.START_TIMESTAMP, transactionStartTimestamp)
            .set(TRANSACTION_START.START_VALUE, "100")
            .returning(TRANSACTION_START.TRANSACTION_PK)
            .fetchOne()
            .getTransactionPk();

        InsertTransactionParams params = InsertTransactionParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .connectorId(1)
            .idTag(idTagFromTransaction)
            .reservationId(id)
            .startTimestamp(transactionStartTimestamp)
            .startMeterValue("100")
            .eventTimestamp(DateTime.now())
            .build();

        assertNoDatabaseException(() -> repository.used(transactionPk, params));

        String status = dslContext.select(RESERVATION.STATUS)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne(RESERVATION.STATUS);
        Assertions.assertEquals("USED", status);

        Integer linkedTransactionPk = dslContext.select(RESERVATION.TRANSACTION_PK)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(id))
            .fetchOne(RESERVATION.TRANSACTION_PK);
        Assertions.assertEquals(transactionPk, linkedTransactionPk);
        Assertions.assertEquals(transactionStartTimestamp, getStatusTimestamp(id));
    }

    private DateTime getStatusTimestamp(int reservationId) {
        return dslContext.select(RESERVATION.STATUS_TIMESTAMP)
            .from(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(reservationId))
            .fetchOne(RESERVATION.STATUS_TIMESTAMP);
    }

    private static InsertReservationParams insertReservationParams(int connectorId) {
        return insertReservationParams(connectorId, KNOWN_OCPP_TAG);
    }

    private static InsertReservationParams insertReservationParams(int connectorId, String idTag) {
        return InsertReservationParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .connectorId(connectorId)
            .idTag(idTag)
            .startTimestamp(DateTime.now())
            .expiryTimestamp(DateTime.now().plusHours(1))
            .build();
    }
}
