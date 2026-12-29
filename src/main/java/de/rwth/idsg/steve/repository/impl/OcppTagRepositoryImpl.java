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
import de.rwth.idsg.steve.repository.OcppTagRepository;
import de.rwth.idsg.steve.repository.dto.OcppTag;
import de.rwth.idsg.steve.repository.dto.OcppTag.OcppTagOverview;
import de.rwth.idsg.steve.web.dto.BooleanType;
import de.rwth.idsg.steve.web.dto.OcppTagForm;
import de.rwth.idsg.steve.web.dto.OcppTagQueryForm;
import jooq.steve.db.tables.OcppTagActivity;
import jooq.steve.db.tables.UserOcppTag;
import jooq.steve.db.tables.records.OcppTagActivityRecord;
import jooq.steve.db.tables.records.OcppTagRecord;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;
import org.joda.time.DateTime;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.JoinType;
import org.jooq.Record;
import org.jooq.Result;
import org.jooq.SelectQuery;
import org.jooq.TableField;
import org.jooq.exception.DataAccessException;
import org.springframework.stereotype.Repository;
import org.springframework.util.CollectionUtils;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static de.rwth.idsg.steve.utils.CustomDSL.includes;
import static de.rwth.idsg.steve.utils.DateTimeUtils.humanize;
import static jooq.steve.db.tables.OcppTag.OCPP_TAG;
import static jooq.steve.db.tables.OcppTagActivity.OCPP_TAG_ACTIVITY;
import static jooq.steve.db.tables.UserOcppTag.USER_OCPP_TAG;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 14.08.2014
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class OcppTagRepositoryImpl implements OcppTagRepository {

    private static final OcppTagActivity PARENT_TABLE = OCPP_TAG_ACTIVITY.as("parent");
    private static final UserOcppTag USER_OCPP_TAG_TABLE = USER_OCPP_TAG.as("user_ocpp_tag");

    private final DSLContext ctx;

    @Override
    @SuppressWarnings("unchecked")
    public List<OcppTagOverview> getOverview(OcppTagQueryForm form) {
        var selectQuery = createOverviewQuery();

        if (form.isOcppTagPkSet()) {
            selectQuery.addConditions(OCPP_TAG_ACTIVITY.OCPP_TAG_PK.eq(form.getOcppTagPk()));
        }

        if (form.isIdTagSet()) {
            selectQuery.addConditions(OCPP_TAG_ACTIVITY.ID_TAG.eq(form.getIdTag()));
        }

        if (form.isParentIdTagSet()) {
            selectQuery.addConditions(OCPP_TAG_ACTIVITY.PARENT_ID_TAG.eq(form.getParentIdTag()));
        }

        if (form.isUserIdSet()) {
            selectQuery.addConditions(USER_OCPP_TAG_TABLE.USER_PK.eq(form.getUserId()));
        }

        if (form.isNoteSet()) {
            selectQuery.addConditions(includes(OCPP_TAG_ACTIVITY.NOTE, form.getNote()));
        }

        switch (form.getUserFilter()) {
            case OnlyTagsWithUser:
                selectQuery.addConditions(USER_OCPP_TAG_TABLE.USER_PK.isNotNull());
                break;
            case OnlyTagsWithoutUser:
                selectQuery.addConditions(USER_OCPP_TAG_TABLE.USER_PK.isNull());
                break;
            default:
                break;
        }

        switch (form.getExpired()) {
            case ALL:
                break;

            case TRUE:
                selectQuery.addConditions(OCPP_TAG_ACTIVITY.EXPIRY_DATE.lessOrEqual(DateTime.now()));
                break;

            case FALSE:
                selectQuery.addConditions(
                        OCPP_TAG_ACTIVITY.EXPIRY_DATE.isNull().or(OCPP_TAG_ACTIVITY.EXPIRY_DATE.greaterThan(DateTime.now()))
                );
                break;

            default:
                throw new SteveException("Unknown enum type");
        }

        processBooleanType(selectQuery, OCPP_TAG_ACTIVITY.IN_TRANSACTION, form.getInTransaction());
        processBooleanType(selectQuery, OCPP_TAG_ACTIVITY.BLOCKED, form.getBlocked());

        return selectQuery.fetch(r -> fillOverview(new OcppTagOverview(), r));
    }

    @Override
    public @Nullable OcppTag.OcppTagDetails getDetails(int ocppTagPk) {
        var selectQuery = createOverviewQuery();
        selectQuery.addConditions(OCPP_TAG_ACTIVITY.OCPP_TAG_PK.eq(ocppTagPk));

        var r = selectQuery.fetchOne();
        if (r == null) {
            return null;
        }

        return fillOverview(new OcppTag.OcppTagDetails(), r);
    }

    @Override
    public Result<OcppTagActivityRecord> getRecords() {
        return ctx.selectFrom(OCPP_TAG_ACTIVITY)
                  .fetch();
    }

    @Override
    public Result<OcppTagActivityRecord> getRecords(Collection<String> idTagList) {
        return ctx.selectFrom(OCPP_TAG_ACTIVITY)
                  .where(OCPP_TAG_ACTIVITY.ID_TAG.in(idTagList))
                  .fetch();
    }

    @Override
    public OcppTagActivityRecord getRecord(String idTag) {
        return ctx.selectFrom(OCPP_TAG_ACTIVITY)
                  .where(OCPP_TAG_ACTIVITY.ID_TAG.equal(idTag))
                  .fetchOne();
    }

    @Override
    public OcppTagActivityRecord getRecord(int ocppTagPk) {
        return ctx.selectFrom(OCPP_TAG_ACTIVITY)
                  .where(OCPP_TAG_ACTIVITY.OCPP_TAG_PK.equal(ocppTagPk))
                  .fetchOne();
    }

    @Override
    public List<String> getIdTags() {
        return ctx.select(OCPP_TAG.ID_TAG)
                  .from(OCPP_TAG)
                  .fetch(OCPP_TAG.ID_TAG);
    }

    @Override
    public List<String> getIdTags(Collection<String> idTagList) {
        if (CollectionUtils.isEmpty(idTagList)) {
            return Collections.emptyList();
        }
        return ctx.select(OCPP_TAG.ID_TAG)
                  .from(OCPP_TAG)
                  .where(OCPP_TAG.ID_TAG.in(idTagList))
                  .fetch(OCPP_TAG.ID_TAG);
    }

    @Override
    public List<String> getIdTagsWithoutUser() {
        return ctx.select(OCPP_TAG.ID_TAG)
            .from(OCPP_TAG)
            .leftJoin(USER_OCPP_TAG).on(OCPP_TAG.OCPP_TAG_PK.eq(USER_OCPP_TAG.OCPP_TAG_PK))
            .where(USER_OCPP_TAG.OCPP_TAG_PK.isNull())
            .orderBy(OCPP_TAG.ID_TAG)
            .fetch(OCPP_TAG.ID_TAG);
    }

    @Override
    public List<String> getActiveIdTags() {
        List<Condition> conditions = getConditionsForActive();

        return ctx.select(OCPP_TAG_ACTIVITY.ID_TAG)
                  .from(OCPP_TAG_ACTIVITY)
                  .where(conditions)
                  .fetch(OCPP_TAG_ACTIVITY.ID_TAG);
    }

    @Override
    public List<String> getParentIdTags() {
        return ctx.selectDistinct(OCPP_TAG.PARENT_ID_TAG)
                  .from(OCPP_TAG)
                  .where(OCPP_TAG.PARENT_ID_TAG.isNotNull())
                  .fetch(OCPP_TAG.PARENT_ID_TAG);
    }

    @Override
    public Map<String, String> getParentIdTags(Collection<String> idTags) {
        if (CollectionUtils.isEmpty(idTags)) {
            return Collections.emptyMap();
        }

        var notNullIdTags = idTags.stream().filter(Objects::nonNull).collect(Collectors.toSet());

        return ctx.select(
                OCPP_TAG.ID_TAG,
                OCPP_TAG.PARENT_ID_TAG)
            .from(OCPP_TAG)
            .where(OCPP_TAG.ID_TAG.in(notNullIdTags))
            .fetchMap(OCPP_TAG.ID_TAG, OCPP_TAG.PARENT_ID_TAG);
    }

    @Override
    public void addOcppTagList(List<String> idTagList) {
        List<OcppTagRecord> batch = idTagList.stream()
                                             .map(s -> ctx.newRecord(OCPP_TAG)
                                                          .setIdTag(s))
                                             .collect(Collectors.toList());

        ctx.batchInsert(batch).execute();
    }

    @Override
    public int addOcppTag(OcppTagForm u) {
        try {
            return ctx.insertInto(OCPP_TAG)
                      .set(OCPP_TAG.ID_TAG, u.getIdTag())
                      .set(OCPP_TAG.PARENT_ID_TAG, u.getParentIdTag())
                      .set(OCPP_TAG.EXPIRY_DATE, u.getExpiryDate())
                      .set(OCPP_TAG.MAX_ACTIVE_TRANSACTION_COUNT, u.getMaxActiveTransactionCount())
                      .set(OCPP_TAG.NOTE, u.getNote())
                      .returning(OCPP_TAG.OCPP_TAG_PK)
                      .fetchOne()
                      .getOcppTagPk();

        } catch (DataAccessException e) {
            if (e.getCause() instanceof SQLIntegrityConstraintViolationException) {
                throw new SteveException.AlreadyExists("The idTag '%s' exists already.", u.getIdTag());
            } else {
                throw new SteveException("Execution of addOcppTag for idTag '%s' FAILED.", u.getIdTag(), e);
            }
        }
    }

    @Override
    public void updateOcppTag(OcppTagForm u) {
        try {
            ctx.update(OCPP_TAG)
               .set(OCPP_TAG.PARENT_ID_TAG, u.getParentIdTag())
               .set(OCPP_TAG.EXPIRY_DATE, u.getExpiryDate())
               .set(OCPP_TAG.MAX_ACTIVE_TRANSACTION_COUNT, u.getMaxActiveTransactionCount())
               .set(OCPP_TAG.NOTE, u.getNote())
               .where(OCPP_TAG.OCPP_TAG_PK.equal(u.getOcppTagPk()))
               .execute();
        } catch (DataAccessException e) {
            throw new SteveException("Execution of updateOcppTag for idTag '%s' FAILED.", u.getIdTag(), e);
        }
    }

    @Override
    public void deleteOcppTag(int ocppTagPk) {
        try {
            ctx.delete(OCPP_TAG)
               .where(OCPP_TAG.OCPP_TAG_PK.equal(ocppTagPk))
               .execute();
        } catch (DataAccessException e) {
            throw new SteveException("Execution of deleteOcppTag for idTag FAILED.", e);
        }
    }

    private void processBooleanType(SelectQuery selectQuery,
                                    TableField<OcppTagActivityRecord, Boolean> field,
                                    BooleanType type) {
        if (type != BooleanType.ALL) {
            selectQuery.addConditions(field.eq(type.getBoolValue()));
        }
    }

    private static List<Condition> getConditionsForActive() {
        var activeTxCondition = OCPP_TAG_ACTIVITY.ACTIVE_TRANSACTION_COUNT.lessThan(OCPP_TAG_ACTIVITY.MAX_ACTIVE_TRANSACTION_COUNT.cast(Long.class))
            .or(OCPP_TAG_ACTIVITY.MAX_ACTIVE_TRANSACTION_COUNT.lessThan(0));

        var blockedCondition = OCPP_TAG_ACTIVITY.BLOCKED.isFalse();

        var expiryCondition = OCPP_TAG_ACTIVITY.EXPIRY_DATE.isNull()
            .or(OCPP_TAG_ACTIVITY.EXPIRY_DATE.greaterThan(DateTime.now()));

        return new ArrayList<>(List.of(activeTxCondition, blockedCondition, expiryCondition));
    }

    /**
     * The columns of {@link OcppTagOverview}, without conditions. Callers may add columns and conditions.
     */
    private SelectQuery<Record> createOverviewQuery() {
        var selectQuery = ctx.selectQuery();
        selectQuery.addFrom(OCPP_TAG_ACTIVITY);

        selectQuery.addSelect(
            OCPP_TAG_ACTIVITY.OCPP_TAG_PK,
            PARENT_TABLE.OCPP_TAG_PK,
            OCPP_TAG_ACTIVITY.ID_TAG,
            OCPP_TAG_ACTIVITY.PARENT_ID_TAG,
            OCPP_TAG_ACTIVITY.EXPIRY_DATE,
            OCPP_TAG_ACTIVITY.IN_TRANSACTION,
            OCPP_TAG_ACTIVITY.BLOCKED,
            OCPP_TAG_ACTIVITY.MAX_ACTIVE_TRANSACTION_COUNT,
            OCPP_TAG_ACTIVITY.ACTIVE_TRANSACTION_COUNT,
            OCPP_TAG_ACTIVITY.NOTE,
            USER_OCPP_TAG_TABLE.USER_PK
        );

        selectQuery.addJoin(
            PARENT_TABLE,
            JoinType.LEFT_OUTER_JOIN,
            PARENT_TABLE.ID_TAG.eq(OCPP_TAG_ACTIVITY.PARENT_ID_TAG)
        );
        selectQuery.addJoin(
            USER_OCPP_TAG_TABLE,
            JoinType.LEFT_OUTER_JOIN,
            USER_OCPP_TAG_TABLE.OCPP_TAG_PK.eq(OCPP_TAG_ACTIVITY.OCPP_TAG_PK)
        );

        return selectQuery;
    }

    /**
     * Sets the fields of {@link OcppTagOverview} from a record of {@link #createOverviewQuery()}. Shared by the
     * overview and the details, so that a new field only needs to be added here.
     */
    private static <T extends OcppTagOverview> T fillOverview(T target, Record r) {
        target.setOcppTagPk(r.get(OCPP_TAG_ACTIVITY.OCPP_TAG_PK))
            .setParentOcppTagPk(r.get(PARENT_TABLE.OCPP_TAG_PK))
            .setIdTag(r.get(OCPP_TAG_ACTIVITY.ID_TAG))
            .setParentIdTag(r.get(OCPP_TAG_ACTIVITY.PARENT_ID_TAG))
            .setExpiryDate(r.get(OCPP_TAG_ACTIVITY.EXPIRY_DATE))
            .setExpiryDateFormatted(humanize(r.get(OCPP_TAG_ACTIVITY.EXPIRY_DATE)))
            .setInTransaction(r.get(OCPP_TAG_ACTIVITY.IN_TRANSACTION))
            .setBlocked(r.get(OCPP_TAG_ACTIVITY.BLOCKED))
            .setMaxActiveTransactionCount(r.get(OCPP_TAG_ACTIVITY.MAX_ACTIVE_TRANSACTION_COUNT))
            .setActiveTransactionCount(r.get(OCPP_TAG_ACTIVITY.ACTIVE_TRANSACTION_COUNT))
            .setNote(r.get(OCPP_TAG_ACTIVITY.NOTE))
            .setUserPk(r.get(USER_OCPP_TAG_TABLE.USER_PK));
        return target;
    }
}
