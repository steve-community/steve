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
package de.rwth.idsg.steve.service;

import de.rwth.idsg.steve.SteveException;
import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.ocpp.ChargePointServiceInvokerImpl;
import de.rwth.idsg.steve.ocpp.CommunicationTask;
import de.rwth.idsg.steve.ocpp.OcppCallback;
import de.rwth.idsg.steve.ocpp.OcppVersion;
import de.rwth.idsg.steve.ocpp.task.CancelReservationTask;
import de.rwth.idsg.steve.ocpp.task.CertificateSignedTask;
import de.rwth.idsg.steve.ocpp.task.ChangeAvailabilityTask;
import de.rwth.idsg.steve.ocpp.task.ChangeConfigurationTask;
import de.rwth.idsg.steve.ocpp.task.ClearCacheTask;
import de.rwth.idsg.steve.ocpp.task.ClearChargingProfileTask;
import de.rwth.idsg.steve.ocpp.task.DataTransferTask;
import de.rwth.idsg.steve.ocpp.task.DeleteCertificateTask;
import de.rwth.idsg.steve.ocpp.task.ExtendedTriggerMessageTask;
import de.rwth.idsg.steve.ocpp.task.GetCompositeScheduleTask;
import de.rwth.idsg.steve.ocpp.task.GetConfigurationTask;
import de.rwth.idsg.steve.ocpp.task.GetDiagnosticsTask;
import de.rwth.idsg.steve.ocpp.task.GetInstalledCertificateIdsTask;
import de.rwth.idsg.steve.ocpp.task.GetLocalListVersionTask;
import de.rwth.idsg.steve.ocpp.task.GetLogTask;
import de.rwth.idsg.steve.ocpp.task.InstallCertificateTask;
import de.rwth.idsg.steve.ocpp.task.RemoteStartTransactionTask;
import de.rwth.idsg.steve.ocpp.task.RemoteStopTransactionTask;
import de.rwth.idsg.steve.ocpp.task.ReserveNowTask;
import de.rwth.idsg.steve.ocpp.task.ResetTask;
import de.rwth.idsg.steve.ocpp.task.SendLocalListTask;
import de.rwth.idsg.steve.ocpp.task.SetChargingProfileTaskAdhoc;
import de.rwth.idsg.steve.ocpp.task.SetChargingProfileTaskFromDB;
import de.rwth.idsg.steve.ocpp.task.SignedUpdateFirmwareTask;
import de.rwth.idsg.steve.ocpp.task.TriggerMessageTask;
import de.rwth.idsg.steve.ocpp.task.UnlockConnectorTask;
import de.rwth.idsg.steve.ocpp.task.UpdateFirmwareTask;
import de.rwth.idsg.steve.ocpp.ws.data.OcppJsonError;
import de.rwth.idsg.steve.repository.CertificateRepository;
import de.rwth.idsg.steve.repository.ChargingProfileRepository;
import de.rwth.idsg.steve.repository.EventRepository;
import de.rwth.idsg.steve.repository.ReservationRepository;
import de.rwth.idsg.steve.repository.TaskStore;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.repository.dto.ChargingProfile;
import de.rwth.idsg.steve.repository.dto.InsertReservationParams;
import de.rwth.idsg.steve.utils.mapper.ChargingProfileDetailsMapper;
import de.rwth.idsg.steve.web.dto.ocpp.CancelReservationParams;
import de.rwth.idsg.steve.web.dto.ocpp.CertificateSignedParams;
import de.rwth.idsg.steve.web.dto.ocpp.ChangeAvailabilityParams;
import de.rwth.idsg.steve.web.dto.ocpp.ChangeConfigurationParams;
import de.rwth.idsg.steve.web.dto.ocpp.ChargePointSelection;
import de.rwth.idsg.steve.web.dto.ocpp.ClearChargingProfileParams;
import de.rwth.idsg.steve.web.dto.ocpp.DataTransferParams;
import de.rwth.idsg.steve.web.dto.ocpp.DeleteCertificateParams;
import de.rwth.idsg.steve.web.dto.ocpp.ExtendedTriggerMessageParams;
import de.rwth.idsg.steve.web.dto.ocpp.GetCompositeScheduleParams;
import de.rwth.idsg.steve.web.dto.ocpp.GetConfigurationParams;
import de.rwth.idsg.steve.web.dto.ocpp.GetDiagnosticsParams;
import de.rwth.idsg.steve.web.dto.ocpp.GetInstalledCertificateIdsParams;
import de.rwth.idsg.steve.web.dto.ocpp.GetLogParams;
import de.rwth.idsg.steve.web.dto.ocpp.InstallCertificateParams;
import de.rwth.idsg.steve.web.dto.ocpp.MultipleChargePointSelect;
import de.rwth.idsg.steve.web.dto.ocpp.RemoteStartTransactionParams;
import de.rwth.idsg.steve.web.dto.ocpp.RemoteStopTransactionParams;
import de.rwth.idsg.steve.web.dto.ocpp.ReserveNowParams;
import de.rwth.idsg.steve.web.dto.ocpp.ResetParams;
import de.rwth.idsg.steve.web.dto.ocpp.SendLocalListParams;
import de.rwth.idsg.steve.web.dto.ocpp.SetChargingProfileParams;
import de.rwth.idsg.steve.web.dto.ocpp.SignedUpdateFirmwareParams;
import de.rwth.idsg.steve.web.dto.ocpp.SingleChargePointSelect;
import de.rwth.idsg.steve.web.dto.ocpp.TriggerMessageParams;
import de.rwth.idsg.steve.web.dto.ocpp.UnlockConnectorParams;
import de.rwth.idsg.steve.web.dto.ocpp.UpdateFirmwareParams;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import ocpp._2022._02.security.CertificateSignedResponse.CertificateSignedStatusEnumType;
import ocpp._2022._02.security.DeleteCertificateResponse.DeleteCertificateStatusEnumType;
import ocpp._2022._02.security.GetInstalledCertificateIdsResponse;
import ocpp._2022._02.security.GetLogResponse;
import ocpp._2022._02.security.InstallCertificateResponse.InstallCertificateStatusEnumType;
import ocpp._2022._02.security.SignedUpdateFirmwareResponse.UpdateFirmwareStatusEnumType;
import ocpp.cp._2015._10.AvailabilityStatus;
import ocpp.cp._2015._10.CancelReservationStatus;
import ocpp.cp._2015._10.ChargingProfilePurposeType;
import ocpp.cp._2015._10.ChargingProfileStatus;
import ocpp.cp._2015._10.ClearCacheStatus;
import ocpp.cp._2015._10.ClearChargingProfileStatus;
import ocpp.cp._2015._10.ConfigurationStatus;
import ocpp.cp._2015._10.GetCompositeScheduleResponse;
import ocpp.cp._2015._10.GetDiagnosticsResponse;
import ocpp.cp._2015._10.RemoteStartStopStatus;
import ocpp.cp._2015._10.ReservationStatus;
import ocpp.cp._2015._10.ResetStatus;
import ocpp.cp._2015._10.SetChargingProfileRequest;
import ocpp.cp._2015._10.TriggerMessageStatus;
import ocpp.cp._2015._10.UnlockStatus;
import ocpp.cp._2015._10.UpdateStatus;
import ocpp.cs._2015._10.RegistrationStatus;
import org.joda.time.DateTime;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

import static de.rwth.idsg.steve.ocpp.task.UpdateFirmwareTask.UpdateFirmwareResponseStatus;
import static ocpp._2022._02.security.ExtendedTriggerMessageResponse.TriggerMessageStatusEnumType;
import static ocpp.cp._2015._10.ConfigurationStatus.ACCEPTED;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 05.01.2025
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChargePointServiceClient {

    private final ChargingProfileRepository chargingProfileRepository;
    private final ReservationRepository reservationRepository;
    private final OcppTagService ocppTagService;
    private final ChargePointService chargePointService;
    private final CertificateRepository certificateRepository;
    private final EventRepository eventRepository;

    private final SteveProperties steveProperties;
    private final TaskExecutor taskExecutor;
    private final TaskStore taskStore;
    private final ChargePointServiceInvokerImpl invoker;

    /**
     * From OCPP 1.6 spec: "While in pending state, the following Central System initiated messages are not allowed:
     * RemoteStartTransaction.req and RemoteStopTransaction.req". Conversely, all other operations are allowed.
     */
    private static final List<RegistrationStatus> STATUS_FILTER_DEFAULT = List.of(RegistrationStatus.ACCEPTED, RegistrationStatus.PENDING);
    private static final List<RegistrationStatus> STATUS_FILTER_TX = List.of(RegistrationStatus.ACCEPTED);

    // -------------------------------------------------------------------------
    // Multiple Execution - since OCPP 1.2
    // -------------------------------------------------------------------------

    @SafeVarargs
    public final int changeAvailability(ChangeAvailabilityParams params,
                                        OcppCallback<AvailabilityStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new ChangeAvailabilityTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.changeAvailability(c, task));
    }

    @SafeVarargs
    public final int changeConfiguration(ChangeConfigurationParams params,
                                         OcppCallback<ConfigurationStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new ChangeConfigurationTask(params, chargePointService);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        // after successfully changing config at station, get all configs from station
        // for us to have the final snapshots of them (i.e. to update database).
        //
        // however, do this only when NOT working with OCTT, because this message throws OCTT off.
        if (!steveProperties.getOcpp().isOcttQuirksEnabled()) {

            task.addCallback(new OcppCallback<>() {
                @Override
                public void success(CommunicationTask<?, ConfigurationStatus> task, String chargeBoxId, ConfigurationStatus response) {
                    // only the station that accepted, not every selected station
                    if (response != ACCEPTED) {
                        return;
                    }
                    // GetConfiguration was not there in Ocpp 1.2
                    if (stations.get(chargeBoxId).getOcppProtocol().getVersion() != OcppVersion.V_12) {
                        var params = new GetConfigurationParams();
                        params.selectStations(chargeBoxId);
                        getConfiguration(params);
                    }
                }

                @Override
                public void success(CommunicationTask<?, ConfigurationStatus> task, String chargeBoxId, OcppJsonError error) {

                }

                @Override
                public void failed(CommunicationTask<?, ConfigurationStatus> task, String chargeBoxId, Exception e) {

                }
            });
        }

        return executeForEach(task, stations, c -> invoker.changeConfiguration(c, task));
    }

    @SafeVarargs
    public final int clearCache(MultipleChargePointSelect params,
                                OcppCallback<ClearCacheStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new ClearCacheTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.clearCache(c, task));
    }

    @SafeVarargs
    public final int getDiagnostics(GetDiagnosticsParams params,
                                    OcppCallback<GetDiagnosticsResponse>... callbacks) {
        var stations = lookUpStations(params);
        var task = new GetDiagnosticsTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.getDiagnostics(c, task));
    }

    @SafeVarargs
    public final int reset(ResetParams params,
                           OcppCallback<ResetStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new ResetTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.reset(c, task));
    }

    @SafeVarargs
    public final int updateFirmware(UpdateFirmwareParams params,
                                    OcppCallback<UpdateFirmwareResponseStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new UpdateFirmwareTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.updateFirmware(c, task));
    }

    // -------------------------------------------------------------------------
    // Single Execution - since OCPP 1.2
    // -------------------------------------------------------------------------

    @SafeVarargs
    public final int remoteStartTransaction(RemoteStartTransactionParams params,
                                            OcppCallback<RemoteStartStopStatus>... callbacks) {
        var stations = lookUpStations(params, STATUS_FILTER_TX);

        ocpp.cp._2015._10.ChargingProfile chargingProfile = null;
        Integer chargingProfilePk = params.getChargingProfilePk();
        if (chargingProfilePk != null) {
            var details = chargingProfileRepository.getDetails(chargingProfilePk);
            chargingProfile = ChargingProfileDetailsMapper.mapToOcpp(details, null);
            if (chargingProfile.getChargingProfilePurpose() != ChargingProfilePurposeType.TX_PROFILE) {
                throw new SteveException("ChargingProfilePurposeType is not TX_PROFILE");
            }
        }

        var task = new RemoteStartTransactionTask(params, chargingProfile);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.remoteStartTransaction(c, task));
    }

    @SafeVarargs
    public final int remoteStopTransaction(RemoteStopTransactionParams params,
                                           OcppCallback<RemoteStartStopStatus>... callbacks) {
        var stations = lookUpStations(params, STATUS_FILTER_TX);
        var task = new RemoteStopTransactionTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.remoteStopTransaction(c, task));
    }

    @SafeVarargs
    public final int unlockConnector(UnlockConnectorParams params,
                                     OcppCallback<UnlockStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new UnlockConnectorTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.unlockConnector(c, task));
    }

    // -------------------------------------------------------------------------
    // Multiple Execution - since OCPP 1.5
    // -------------------------------------------------------------------------

    @SafeVarargs
    public final int dataTransfer(DataTransferParams params,
                                  OcppCallback<ocpp.cp._2015._10.DataTransferResponse>... callbacks) {
        var stations = lookUpStations(params);
        var task = new DataTransferTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.dataTransfer(c, task));
    }

    @SafeVarargs
    public final int getConfiguration(GetConfigurationParams params,
                                      OcppCallback<GetConfigurationTask.ConfigurationKeyValues>... callbacks) {
        var stations = lookUpStations(params);
        var task = new GetConfigurationTask(params, chargePointService);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.getConfiguration(c, task));
    }

    @SafeVarargs
    public final int getLocalListVersion(MultipleChargePointSelect params,
                                         OcppCallback<Integer>... callbacks) {
        var stations = lookUpStations(params);
        var task = new GetLocalListVersionTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.getLocalListVersion(c, task));
    }

    @SafeVarargs
    public final int sendLocalList(SendLocalListParams params,
                                   OcppCallback<UpdateStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new SendLocalListTask(params, ocppTagService);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.sendLocalList(c, task));
    }

    // -------------------------------------------------------------------------
    // Single Execution - since OCPP 1.5
    // -------------------------------------------------------------------------

    @SafeVarargs
    public final int reserveNow(ReserveNowParams params,
                                OcppCallback<ReservationStatus>... callbacks) {
        var stations = lookUpStations(params);

        InsertReservationParams res = InsertReservationParams.builder()
            .idTag(params.getIdTag())
            .chargeBoxId(params.getChargeBoxIdList().getFirst())
            .connectorId(params.getConnectorId())
            .startTimestamp(DateTime.now())
            .expiryTimestamp(params.getExpiry())
            .build();

        int reservationId = reservationRepository.insert(res);
        String parentIdTag = ocppTagService.getParentIdtag(params.getIdTag());

        var task = new ReserveNowTask(params, reservationId, parentIdTag, reservationRepository);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.reserveNow(c, task));
    }

    @SafeVarargs
    public final int cancelReservation(CancelReservationParams params,
                                       OcppCallback<CancelReservationStatus>... callbacks) {
        validateReservationAtStation(params);
        var stations = lookUpStations(params);
        var task = new CancelReservationTask(params, reservationRepository);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.cancelReservation(c, task));
    }

    // -------------------------------------------------------------------------
    // Multiple Execution - since OCPP 1.6
    // -------------------------------------------------------------------------

    @SafeVarargs
    public final int triggerMessage(TriggerMessageParams params,
                                    OcppCallback<TriggerMessageStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new TriggerMessageTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.triggerMessage(c, task));
    }

    /**
     * Sends a charging profile that is not stored in the database (ad hoc).
     */
    @SafeVarargs
    public final int setChargingProfile(MultipleChargePointSelect params,
                                        SetChargingProfileRequest request,
                                        OcppCallback<ChargingProfileStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new SetChargingProfileTaskAdhoc(params, request);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.setChargingProfile(c, task));
    }

    @SafeVarargs
    public final int setChargingProfile(SetChargingProfileParams params,
                                        OcppCallback<ChargingProfileStatus>... callbacks) {
        var stations = lookUpStations(params);
        var details = chargingProfileRepository.getDetails(params.getChargingProfilePk());

        var task = new SetChargingProfileTaskFromDB(params, details, chargingProfileRepository);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.setChargingProfile(c, task));
    }

    @SafeVarargs
    public final int clearChargingProfile(ClearChargingProfileParams params,
                                          OcppCallback<ClearChargingProfileStatus>... callbacks) {
        var stations = lookUpStations(params);
        var task = new ClearChargingProfileTask(params, chargingProfileRepository);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.clearChargingProfile(c, task));
    }

    @SafeVarargs
    public final int getCompositeSchedule(GetCompositeScheduleParams params,
                                          OcppCallback<GetCompositeScheduleResponse>... callbacks) {
        var stations = lookUpStations(params);
        var task = new GetCompositeScheduleTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.getCompositeSchedule(c, task));
    }

    // -------------------------------------------------------------------------
    // "Improved security for OCPP 1.6-J" additions
    // -------------------------------------------------------------------------

    @SafeVarargs
    public final int extendedTriggerMessage(ExtendedTriggerMessageParams params,
                                            OcppCallback<TriggerMessageStatusEnumType>... callbacks) {
        var stations = lookUpStations(params);
        var task = new ExtendedTriggerMessageTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.extendedTriggerMessage(c, task));
    }

    @SafeVarargs
    public final int getLog(GetLogParams params,
                            OcppCallback<GetLogResponse>... callbacks) {
        var stations = lookUpStations(params);
        int requestId = eventRepository.insertLogUploadJob(params);

        var task = new GetLogTask(params, requestId);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.getLog(c, task));
    }

    @SafeVarargs
    public final int signedUpdateFirmware(SignedUpdateFirmwareParams params,
                                          OcppCallback<UpdateFirmwareStatusEnumType>... callbacks) {
        var stations = lookUpStations(params);
        int requestId = eventRepository.insertFirmwareUpdateJob(params);

        var task = new SignedUpdateFirmwareTask(params, requestId);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.signedUpdateFirmware(c, task));
    }

    @SafeVarargs
    public final int installCertificate(InstallCertificateParams params,
                                        OcppCallback<InstallCertificateStatusEnumType>... callbacks) {
        var stations = lookUpStations(params);
        var task = new InstallCertificateTask(params);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.installCertificate(c, task));
    }

    @SafeVarargs
    public final int deleteCertificate(DeleteCertificateParams params,
                                       OcppCallback<DeleteCertificateStatusEnumType>... callbacks) {
        validateCertificateAtStation(params);
        var stations = lookUpStations(params);
        var task = new DeleteCertificateTask(params, certificateRepository);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.deleteCertificate(c, task));
    }

    @SafeVarargs
    public final int certificateSigned(CertificateSignedParams params,
                                       OcppCallback<CertificateSignedStatusEnumType>... callbacks) {
        var stations = lookUpStations(params);
        var task = new CertificateSignedTask(params, certificateRepository);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.certificateSigned(c, task));
    }

    @SafeVarargs
    public final int getInstalledCertificateIds(GetInstalledCertificateIdsParams params,
                                                OcppCallback<GetInstalledCertificateIdsResponse>... callbacks) {
        var stations = lookUpStations(params);
        var task = new GetInstalledCertificateIdsTask(params, certificateRepository);

        for (var callback : callbacks) {
            task.addCallback(callback);
        }

        return executeForEach(task, stations, c -> invoker.getInstalledCertificateIds(c, task));
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /**
     * A reservation exists at exactly one station. Scoping the request here protects every
     * entry point (REST API and web UI forms alike) from a mismatched
     * (chargeBoxId, reservationId) pair cancelling another station's reservation.
     */
    private void validateReservationAtStation(CancelReservationParams params) {
        Integer reservationId = params.getReservationId();
        if (reservationId == null) {
            return; // not this method's responsibility
        }

        String chargeBoxId = params.getChargeBoxIdList().getFirst();
        if (!reservationRepository.getActiveReservationIds(chargeBoxId).contains(reservationId)) {
            throw new SteveException.BadRequest("This reservation is not active at this station.");
        }
    }

    /**
     * An installed certificate exists at exactly one station. Scoping the request here protects
     * every entry point from a mismatched (chargeBoxId, installedCertificateId) pair deleting
     * another station's certificate row.
     */
    private void validateCertificateAtStation(DeleteCertificateParams params) {
        Long installedCertificateId = params.getInstalledCertificateId();
        if (installedCertificateId == null) {
            return; // not this method's responsibility
        }

        String chargeBoxId = params.getChargeBoxIdList().getFirst();
        if (!certificateRepository.getInstalledCertificateIds(chargeBoxId).contains(installedCertificateId)) {
            throw new SteveException.BadRequest("This certificate is not installed at this station.");
        }
    }

    private Map<String, ChargePointSelect> lookUpStations(ChargePointSelection params) {
        return lookUpStations(params, STATUS_FILTER_DEFAULT);
    }

    /**
     * The user selects the stations by their chargeBoxIds only. Before anything else, every operation looks up how
     * to communicate with them (protocol, endpoint address), such that the caller learns right away if none of them
     * is eligible, and nothing is stored in this case.
     *
     * @return by chargeBoxId, without the stations that are unknown or not eligible for communication
     * @throws SteveException.BadRequest if none of the selected stations is eligible for communication
     */
    private Map<String, ChargePointSelect> lookUpStations(ChargePointSelection params,
                                                          List<RegistrationStatus> inStatusFilter) {
        var chargeBoxIds = params.getChargeBoxIdList();

        if (CollectionUtils.isEmpty(chargeBoxIds)) {
            throw new SteveException.BadRequest("No stations selected.");
        }

        if (params instanceof SingleChargePointSelect && chargeBoxIds.size() != 1) {
            throw new SteveException.BadRequest("This operation is for one station only");
        }

        var stations = new HashMap<String, ChargePointSelect>();

        // Looks up how to communicate with the given stations: JSON stations that are connected, and SOAP stations with
        // an endpoint address and one of the given registration statuses. Unknown or unreachable stations are not in
        // the result. If a station is found with more than one protocol, the first one wins.
        //
        // Only exact matches: the database compares chargeBoxIds case-insensitively, but the task (and its results)
        // know the stations by the IDs as they were selected.
        for (var version : OcppVersion.values()) {
            for (var cps : chargePointService.getChargePoints(version, inStatusFilter, chargeBoxIds)) {
                if (chargeBoxIds.contains(cps.getChargeBoxId())) {
                    stations.putIfAbsent(cps.getChargeBoxId(), cps);
                }
            }
        }

        if (stations.isEmpty()) {
            throw new SteveException.BadRequest("No stations are eligible for communication. Ensure that the chargeBox IDs are correct and the stations are online.");
        }
        if (stations.size() < chargeBoxIds.size()) {
            var missing = chargeBoxIds.stream().filter(id -> !stations.containsKey(id)).toList();
            log.warn("The stations that are not eligible for communication will fail: {}", missing);
        }

        return stations;
    }

    /**
     * @param stations the result of {@link #lookUpStations(ChargePointSelection, List)}
     */
    private int executeForEach(CommunicationTask<?, ?> task,
                               Map<String, ChargePointSelect> stations,
                               Consumer<ChargePointSelect> consumer) {
        int taskId = taskStore.add(task);
        try {
            taskExecutor.execute(() -> {
                // Selected, but not found by the lookup. They fail like any other problem with a station, such that the
                // task finishes (and the API callers waiting for every station get a result for them)
                task.getResultMap().keySet().stream()
                    .filter(chargeBoxId -> !stations.containsKey(chargeBoxId))
                    .forEach(chargeBoxId -> task.failed(chargeBoxId, new SteveException("The station is unknown or not eligible for communication (e.g. not connected or not accepted)")));

                // A problem with one station (e.g. the request cannot be built) must neither prevent
                // the communication with the remaining stations, nor leave the task unfinished.
                for (var cps : stations.values()) {
                    try {
                        consumer.accept(cps);
                    } catch (Exception e) {
                        log.error("Exception occurred for station '{}'", cps.getChargeBoxId(), e);
                        task.failed(cps.getChargeBoxId(), e);
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            taskStore.remove(taskId, task);
            throw e;
        }
        return taskId;
    }
}
