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

import de.rwth.idsg.steve.SteveException;
import de.rwth.idsg.steve.repository.ChargingProfileRepository;
import de.rwth.idsg.steve.repository.dto.ChargingProfile;
import de.rwth.idsg.steve.repository.dto.ChargingProfileAssignment;
import de.rwth.idsg.steve.web.dto.ChargingProfileAssignmentQueryForm;
import de.rwth.idsg.steve.web.dto.ChargingProfileForm;
import de.rwth.idsg.steve.web.dto.ChargingProfileQueryForm;
import jooq.steve.db.enums.EvseTopologySource;
import jooq.steve.db.tables.records.ChargingProfileRecord;
import jooq.steve.db.tables.records.ChargingSchedulePeriodRecord;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import ocpp.cp._2015._10.ChargingProfilePurposeType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joda.time.DateTime;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record1;
import org.jooq.SelectConditionStep;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import org.springframework.util.CollectionUtils;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static de.rwth.idsg.steve.utils.CustomDSL.includes;
import static jooq.steve.db.Tables.CHARGING_PROFILE;
import static jooq.steve.db.Tables.CHARGING_SCHEDULE_PERIOD;
import static jooq.steve.db.Tables.CONNECTOR_CHARGING_PROFILE;
import static jooq.steve.db.Tables.EVSE;
import static jooq.steve.db.tables.ChargeBox.CHARGE_BOX;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 12.11.2018
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class ChargingProfileRepositoryImpl implements ChargingProfileRepository {

    private final DSLContext ctx;

    // -------------------------------------------------------------------------
    // OCPP operations
    // -------------------------------------------------------------------------

    @Override
    public void setProfile(int chargingProfilePk, String chargeBoxId, int connectorId) {
        int evsePk = Ocpp1ConnectorEvseBridge.insertIgnoreConnector(ctx, chargeBoxId, connectorId, false);

        int count = ctx.insertInto(CONNECTOR_CHARGING_PROFILE)
                       .set(CONNECTOR_CHARGING_PROFILE.EVSE_PK, evsePk)
                       .set(CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK, chargingProfilePk)
                       .onDuplicateKeyIgnore()
                       .execute();

        if (count == 0) {
            log.warn("Could not insert charging profile assignment (maybe duplicate?). chargeBoxId={}, connectorId={}, chargingProfilePk={}", chargeBoxId, connectorId, chargingProfilePk);
        }
    }

    @Override
    public void clearProfile(int chargingProfilePk, String chargeBoxId) {
        var evsePkSelect = Ocpp1ConnectorEvseBridge.evsePkSelect(ctx, chargeBoxId);

        ctx.delete(CONNECTOR_CHARGING_PROFILE)
           .where(CONNECTOR_CHARGING_PROFILE.EVSE_PK.in(evsePkSelect))
           .and(CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(chargingProfilePk))
           .execute();
    }

    @Override
    public void clearProfile(@NotNull String chargeBoxId,
                             @Nullable Integer connectorId,
                             @Nullable ChargingProfilePurposeType purpose,
                             @Nullable Integer stackLevel) {

        // -------------------------------------------------------------------------
        // Connector select
        // -------------------------------------------------------------------------

        var evsePkSelect = Ocpp1ConnectorEvseBridge.evsePkSelect(ctx, chargeBoxId, connectorId);

        // -------------------------------------------------------------------------
        // Profile select
        // -------------------------------------------------------------------------

        Condition profilePkCondition;

        if (purpose == null && stackLevel == null) {
            profilePkCondition = DSL.trueCondition();
        } else {
            Condition purposeCondition = (purpose == null) ?  DSL.trueCondition() : CHARGING_PROFILE.CHARGING_PROFILE_PURPOSE.eq(purpose.value());

            Condition stackLevelCondition = (stackLevel == null) ? DSL.trueCondition() : CHARGING_PROFILE.STACK_LEVEL.eq(stackLevel);

            SelectConditionStep<Record1<Integer>> profilePkSelect = ctx.select(CHARGING_PROFILE.CHARGING_PROFILE_PK)
                                                                       .from(CHARGING_PROFILE)
                                                                       .where(purposeCondition)
                                                                       .and(stackLevelCondition);

            profilePkCondition = CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK.in(profilePkSelect);
        }

        // -------------------------------------------------------------------------
        // Delete execution
        // -------------------------------------------------------------------------

        ctx.delete(CONNECTOR_CHARGING_PROFILE)
           .where(CONNECTOR_CHARGING_PROFILE.EVSE_PK.in(evsePkSelect))
           .and(profilePkCondition)
           .execute();
    }

    // -------------------------------------------------------------------------
    // CRUD stuff
    // -------------------------------------------------------------------------

    @Override
    public List<ChargingProfileAssignment> getAssignments(ChargingProfileAssignmentQueryForm query) {
        Condition conditions = EVSE.TOPOLOGY_SOURCE.eq(EvseTopologySource.ocpp1);

        if (query.getChargeBoxId() != null) {
            conditions = conditions.and(CHARGE_BOX.CHARGE_BOX_ID.eq(query.getChargeBoxId()));
        }

        if (query.getChargingProfilePk() != null) {
            conditions = conditions.and(CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(query.getChargingProfilePk()));
        }

        if (query.getChargingProfileDescription() != null) {
            conditions = conditions.and(includes(CHARGING_PROFILE.DESCRIPTION, query.getChargingProfileDescription()));
        }

        return ctx.select(
                        CHARGE_BOX.CHARGE_BOX_PK,
                        CHARGE_BOX.CHARGE_BOX_ID,
                        EVSE.EVSE_ID,
                        CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK,
                        CHARGING_PROFILE.DESCRIPTION)
                  .from(CONNECTOR_CHARGING_PROFILE)
                  .join(EVSE)
                    .on(EVSE.EVSE_PK.eq(CONNECTOR_CHARGING_PROFILE.EVSE_PK))
                  .join(CHARGING_PROFILE)
                    .on(CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK))
                  .join(CHARGE_BOX)
                    .on(CHARGE_BOX.CHARGE_BOX_ID.eq(EVSE.CHARGE_BOX_ID))
                  .where(conditions)
                  .orderBy(
                          CHARGE_BOX.CHARGE_BOX_ID,
                          EVSE.EVSE_ID,
                          CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK)
                  .fetch()
                  .map(k -> ChargingProfileAssignment.builder()
                                                     .chargeBoxPk(k.value1())
                                                     .chargeBoxId(k.value2())
                                                     .connectorId(k.value3())
                                                     .chargingProfilePk(k.value4())
                                                     .chargingProfileDescription(k.value5())
                                                     .build()
                  );
    }

    @Override
    public List<ChargingProfile.BasicInfo> getBasicInfo() {
        return ctx.select(CHARGING_PROFILE.CHARGING_PROFILE_PK, CHARGING_PROFILE.DESCRIPTION)
                  .from(CHARGING_PROFILE)
                  .fetch()
                  .map(r -> new ChargingProfile.BasicInfo(r.value1(), r.value2()));
    }

    @Override
    public List<ChargingProfile.Overview> getOverview(ChargingProfileQueryForm form) {
        Condition conditions = DSL.trueCondition();

        if (form.getChargingProfilePk() != null) {
            conditions = conditions.and(CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(form.getChargingProfilePk()));
        }

        if (form.getStackLevel() != null) {
            conditions = conditions.and(CHARGING_PROFILE.STACK_LEVEL.eq(form.getStackLevel()));
        }

        if (form.getDescription() != null) {
            conditions = conditions.and(includes(CHARGING_PROFILE.DESCRIPTION, form.getDescription()));
        }

        if (form.getProfilePurpose() != null) {
            conditions = conditions.and(CHARGING_PROFILE.CHARGING_PROFILE_PURPOSE.eq(form.getProfilePurpose().value()));
        }

        if (form.getProfileKind() != null) {
            conditions = conditions.and(CHARGING_PROFILE.CHARGING_PROFILE_KIND.eq(form.getProfileKind().value()));
        }

        if (form.getRecurrencyKind() != null) {
            conditions = conditions.and(CHARGING_PROFILE.RECURRENCY_KIND.eq(form.getRecurrencyKind().value()));
        }

        if (form.getValidFrom() != null) {
            conditions = conditions.and(CHARGING_PROFILE.VALID_FROM.greaterOrEqual(form.getValidFrom()));
        }

        if (form.getValidTo() != null) {
            conditions = conditions.and(CHARGING_PROFILE.VALID_TO.lessOrEqual(form.getValidTo()));
        }

        if (form.getChargeBoxId() != null || form.getConnectorId() != null) {
            // Only profiles assigned to a connector of the requested station/connector
            Condition assignment = DSL.trueCondition();
            if (form.getChargeBoxId() != null) {
                assignment = assignment.and(EVSE.CHARGE_BOX_ID.eq(form.getChargeBoxId()));
            }
            if (form.getConnectorId() != null) {
                // The user-facing connector number is EVSE.EVSE_ID. The EVSE_CONNECTOR row is an
                // internal detail and is always created with connector_id 1, no matter which
                // connector the profile is assigned to.
                assignment = assignment.and(EVSE.EVSE_ID.eq(form.getConnectorId()));
            }
            conditions = conditions.and(
                DSL.exists(
                    ctx.selectOne()
                       .from(CONNECTOR_CHARGING_PROFILE)
                       .join(EVSE).on(EVSE.EVSE_PK.eq(CONNECTOR_CHARGING_PROFILE.EVSE_PK))
                       .where(CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(CHARGING_PROFILE.CHARGING_PROFILE_PK))
                       .and(assignment)
                )
            );
        }

        if (Boolean.TRUE.equals(form.getActive())) {
            DateTime now = DateTime.now();
            // A profile without validity bounds (a TxProfile, typically) is active now.
            conditions = conditions.and(CHARGING_PROFILE.VALID_FROM.isNull()
                                         .or(CHARGING_PROFILE.VALID_FROM.le(now)))
                                   .and(CHARGING_PROFILE.VALID_TO.isNull()
                                        .or(CHARGING_PROFILE.VALID_TO.ge(now)));
        }

        return ctx.selectFrom(CHARGING_PROFILE)
                  .where(conditions)
                  .fetch()
                  .map(r -> ChargingProfile.Overview.builder()
                                                    .chargingProfilePk(r.getChargingProfilePk())
                                                    .stackLevel(r.getStackLevel())
                                                    .description(r.getDescription())
                                                    .profilePurpose(r.getChargingProfilePurpose())
                                                    .profileKind(r.getChargingProfileKind())
                                                    .recurrencyKind(r.getRecurrencyKind())
                                                    .validFrom(r.getValidFrom())
                                                    .validTo(r.getValidTo())
                                                    .build()
                  );
    }

    @Override
    public ChargingProfile.Details getDetails(int chargingProfilePk) {
        ChargingProfileRecord profile =
                ctx.selectFrom(CHARGING_PROFILE)
                   .where(CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(chargingProfilePk))
                   .fetchOne();

        if (profile == null) {
            throw new SteveException.NotFound("Charging Profile not found");
        }

        List<ChargingSchedulePeriodRecord> periods =
                ctx.selectFrom(CHARGING_SCHEDULE_PERIOD)
                   .where(CHARGING_SCHEDULE_PERIOD.CHARGING_PROFILE_PK.eq(chargingProfilePk))
                   .fetch();

        return new ChargingProfile.Details(profile, periods);
    }

    @Override
    public boolean exists(int chargingProfilePk) {
        return ctx.selectOne()
            .from(CHARGING_PROFILE)
            .where(CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(chargingProfilePk))
            .fetchOptional()
            .isPresent();
    }

    @Override
    public int add(ChargingProfileForm form) {
        return ctx.transactionResult(configuration -> {
            DSLContext ctx = DSL.using(configuration);
            try {
                int profilePk = ctx.insertInto(CHARGING_PROFILE)
                                   .set(CHARGING_PROFILE.DESCRIPTION, form.getDescription())
                                   .set(CHARGING_PROFILE.NOTE, form.getNote())
                                   .set(CHARGING_PROFILE.STACK_LEVEL, form.getStackLevel())
                                   .set(CHARGING_PROFILE.CHARGING_PROFILE_PURPOSE, form.getChargingProfilePurpose().value())
                                   .set(CHARGING_PROFILE.CHARGING_PROFILE_KIND, form.getChargingProfileKind().value())
                                   .set(CHARGING_PROFILE.RECURRENCY_KIND, form.getRecurrencyKind() == null ? null : form.getRecurrencyKind().value())
                                   .set(CHARGING_PROFILE.VALID_FROM, form.getValidFrom())
                                   .set(CHARGING_PROFILE.VALID_TO, form.getValidTo())
                                   .set(CHARGING_PROFILE.DURATION_IN_SECONDS, form.getDurationInSeconds())
                                   .set(CHARGING_PROFILE.START_SCHEDULE, form.getStartSchedule())
                                   .set(CHARGING_PROFILE.CHARGING_RATE_UNIT, form.getChargingRateUnit().value())
                                   .set(CHARGING_PROFILE.MIN_CHARGING_RATE, form.getMinChargingRate())
                                   .returning(CHARGING_PROFILE.CHARGING_PROFILE_PK)
                                   .fetchOne()
                                   .getChargingProfilePk();

                form.setChargingProfilePk(profilePk);
                insertPeriods(ctx, form);
                return profilePk;

            } catch (DataAccessException e) {
                throw new SteveException("Failed to add the charging profile", e);
            }
        });
    }

    @Override
    public void update(ChargingProfileForm form) {
        checkProfileUsage(form.getChargingProfilePk());

        ctx.transaction(configuration -> {
            DSLContext ctx = DSL.using(configuration);
            try {
                int updateCount = ctx.update(CHARGING_PROFILE)
                   .set(CHARGING_PROFILE.DESCRIPTION, form.getDescription())
                   .set(CHARGING_PROFILE.NOTE, form.getNote())
                   .set(CHARGING_PROFILE.STACK_LEVEL, form.getStackLevel())
                   .set(CHARGING_PROFILE.CHARGING_PROFILE_PURPOSE, form.getChargingProfilePurpose().value())
                   .set(CHARGING_PROFILE.CHARGING_PROFILE_KIND, form.getChargingProfileKind().value())
                   .set(CHARGING_PROFILE.RECURRENCY_KIND, form.getRecurrencyKind() == null ? null : form.getRecurrencyKind().value())
                   .set(CHARGING_PROFILE.VALID_FROM, form.getValidFrom())
                   .set(CHARGING_PROFILE.VALID_TO, form.getValidTo())
                   .set(CHARGING_PROFILE.DURATION_IN_SECONDS, form.getDurationInSeconds())
                   .set(CHARGING_PROFILE.START_SCHEDULE, form.getStartSchedule())
                   .set(CHARGING_PROFILE.CHARGING_RATE_UNIT, form.getChargingRateUnit().value())
                   .set(CHARGING_PROFILE.MIN_CHARGING_RATE, form.getMinChargingRate())
                   .where(CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(form.getChargingProfilePk()))
                   .execute();

                // if there was no update, then the profile does not exist.
                // operations related to periods should not be executed.
                if (updateCount != 1) {
                    return;
                }

                // -------------------------------------------------------------------------
                // the form contains all period information for this schedule. instead of
                // computing a delta about what to insert/update, we can simply delete everything
                // for this profile and re-insert.
                // -------------------------------------------------------------------------

                ctx.delete(CHARGING_SCHEDULE_PERIOD)
                   .where(CHARGING_SCHEDULE_PERIOD.CHARGING_PROFILE_PK.eq(form.getChargingProfilePk()))
                   .execute();

                insertPeriods(ctx, form);

            } catch (DataAccessException e) {
                throw new SteveException("Failed to update the charging profile with id '%s'",
                        form.getChargingProfilePk(), e);
            }
        });
    }

    @Override
    public void delete(int chargingProfilePk) {
        checkProfileUsage(chargingProfilePk);

        ctx.delete(CHARGING_PROFILE)
           .where(CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(chargingProfilePk))
           .execute();
    }

    private void checkProfileUsage(int chargingProfilePk) {
        List<String> r = ctx.select(EVSE.CHARGE_BOX_ID)
                            .from(CONNECTOR_CHARGING_PROFILE)
                            .join(EVSE)
                            .on(EVSE.EVSE_PK.eq(CONNECTOR_CHARGING_PROFILE.EVSE_PK))
                            .where(CONNECTOR_CHARGING_PROFILE.CHARGING_PROFILE_PK.eq(chargingProfilePk))
                            .fetch(EVSE.CHARGE_BOX_ID);
        if (!r.isEmpty()) {
            throw new SteveException("Cannot modify this charging profile, since the following stations are still using it: %s", r);
        }
    }

    private static void insertPeriods(DSLContext ctx, ChargingProfileForm form) {
        if (CollectionUtils.isEmpty(form.getSchedulePeriods())) {
            return;
        }

        List<ChargingSchedulePeriodRecord> r = form.getSchedulePeriods()
                                                   .stream()
                                                   .filter(Objects::nonNull)
                                                   .filter(ChargingProfileForm.SchedulePeriod::isNonEmpty)
                                                   .sorted(Comparator.comparingInt(ChargingProfileForm.SchedulePeriod::getStartPeriodInSeconds))
                                                   .map(k -> ctx.newRecord(CHARGING_SCHEDULE_PERIOD)
                                                                .setChargingProfilePk(form.getChargingProfilePk())
                                                                .setStartPeriodInSeconds(k.getStartPeriodInSeconds())
                                                                .setPowerLimit(k.getPowerLimit())
                                                                .setNumberPhases(k.getNumberPhases()))
                                                   .collect(Collectors.toList());

        ctx.batchInsert(r).execute();
    }
}
