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
import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.OcppVersion;
import de.rwth.idsg.steve.ocpp.task.ChangeConfigurationTask;
import de.rwth.idsg.steve.ocpp.task.ClearCacheTask;
import de.rwth.idsg.steve.ocpp.task.GetConfigurationTask;
import de.rwth.idsg.steve.repository.CertificateRepository;
import de.rwth.idsg.steve.repository.ChargingProfileRepository;
import de.rwth.idsg.steve.repository.EventRepository;
import de.rwth.idsg.steve.repository.ReservationRepository;
import de.rwth.idsg.steve.repository.TaskStore;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.web.dto.ocpp.ChangeConfigurationParams;
import de.rwth.idsg.steve.web.dto.ocpp.CancelReservationParams;
import de.rwth.idsg.steve.web.dto.ocpp.DeleteCertificateParams;
import de.rwth.idsg.steve.web.dto.ocpp.GetLogParams;
import de.rwth.idsg.steve.web.dto.ocpp.MultipleChargePointSelect;
import de.rwth.idsg.steve.web.dto.ocpp.RemoteStopTransactionParams;
import de.rwth.idsg.steve.web.dto.ocpp.ReserveNowParams;
import ocpp.cp._2015._10.ClearCacheStatus;
import ocpp.cp._2015._10.ConfigurationStatus;
import ocpp.cs._2015._10.RegistrationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class ChargePointServiceClientTest {

    @Mock
    private ChargingProfileRepository chargingProfileRepository;
    @Mock
    private ReservationRepository reservationRepository;
    @Mock
    private OcppTagService ocppTagService;
    @Mock
    private ChargePointService chargePointService;
    @Mock
    private CertificateRepository certificateRepository;
    @Mock
    private EventRepository eventRepository;
    @Mock
    private SteveProperties steveProperties;
    @Mock
    private TaskExecutor taskExecutor;
    @Mock
    private TaskStore taskStore;
    @Mock
    private ChargePointServiceInvokerImpl invoker;

    @InjectMocks
    private ChargePointServiceClient client;

    /** An executor that processes the work on the calling thread. */
    private final TaskExecutor directExecutor = Runnable::run;

    private static final String STATION_A = "station-a";
    private static final int OWN_RESERVATION_ID = 7;
    private static final int OTHER_RESERVATION_ID = 8;
    private static final long OWN_CERTIFICATE_ID = 29L;
    private static final long OTHER_CERTIFICATE_ID = 30L;

    @Test
    public void clearCache_storesTaskBeforeSchedulingIt() {
        var params = new MultipleChargePointSelect();
        params.selectStations("station");
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, "station"));
        when(taskStore.add(any(CommunicationTask.class))).thenReturn(42);

        int taskId = client.clearCache(params);

        var taskCaptor = ArgumentCaptor.forClass(CommunicationTask.class);
        InOrder order = inOrder(taskStore, taskExecutor);
        order.verify(taskStore).add(taskCaptor.capture());
        order.verify(taskExecutor).execute(any(Runnable.class));
        assertEquals(42, taskId);
    }

    @Test
    public void cancelReservation_rejectsAReservationOfAnotherStation() {
        var params = new CancelReservationParams();
        params.selectStations(STATION_A);
        params.setReservationId(OTHER_RESERVATION_ID);
        when(reservationRepository.getActiveReservationIds(STATION_A)).thenReturn(List.of(OWN_RESERVATION_ID));

        assertThrows(SteveException.BadRequest.class, () -> client.cancelReservation(params));

        verifyNoInteractions(invoker, taskStore);
    }

    @Test
    public void cancelReservation_acceptsAReservationOfTheStation() {
        // process the scheduled communication on the calling thread
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);

        var params = new CancelReservationParams();
        params.selectStations(STATION_A);
        params.setReservationId(OWN_RESERVATION_ID);
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, STATION_A));
        when(reservationRepository.getActiveReservationIds(STATION_A)).thenReturn(List.of(OWN_RESERVATION_ID));
        when(taskStore.add(any(CommunicationTask.class))).thenReturn(42);

        int taskId = client.cancelReservation(params);

        assertEquals(42, taskId);
        verify(invoker, times(1)).cancelReservation(any(), any());
    }

    @Test
    public void deleteCertificate_rejectsACertificateOfAnotherStation() {
        var params = new DeleteCertificateParams();
        params.selectStations(STATION_A);
        params.setInstalledCertificateId(OTHER_CERTIFICATE_ID);
        when(certificateRepository.getInstalledCertificateIds(STATION_A)).thenReturn(List.of(OWN_CERTIFICATE_ID));

        assertThrows(SteveException.BadRequest.class, () -> client.deleteCertificate(params));

        verifyNoInteractions(invoker, taskStore);
    }

    @Test
    public void deleteCertificate_acceptsACertificateOfTheStation() {
        // process the scheduled communication on the calling thread
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);

        var params = new DeleteCertificateParams();
        params.selectStations(STATION_A);
        params.setInstalledCertificateId(OWN_CERTIFICATE_ID);
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, STATION_A));
        when(certificateRepository.getInstalledCertificateIds(STATION_A)).thenReturn(List.of(OWN_CERTIFICATE_ID));
        when(taskStore.add(any(CommunicationTask.class))).thenReturn(42);

        int taskId = client.deleteCertificate(params);

        assertEquals(42, taskId);
        verify(invoker, times(1)).deleteCertificate(any(), any());
    }

    @Test
    public void changeConfiguration_followUpQueriesOnlyTheRespondingStation() {
        var ocppProperties = mock(SteveProperties.Ocpp.class);
        when(steveProperties.getOcpp()).thenReturn(ocppProperties);
        when(ocppProperties.isOcttQuirksEnabled()).thenReturn(false);

        // process the scheduled communication on the calling thread
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);

        var params = new ChangeConfigurationParams();
        params.selectStations("station-a", "station-b");
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, "station-a"),
                    new ChargePointSelect(OcppProtocol.V_16_JSON, "station-b"));

        client.changeConfiguration(params);

        var changeTaskCaptor = ArgumentCaptor.forClass(ChangeConfigurationTask.class);
        verify(invoker, times(2)).changeConfiguration(any(), changeTaskCaptor.capture());
        var changeTask = changeTaskCaptor.getAllValues().get(0);

        // station-a accepts the configuration change
        changeTask.success("station-a", ConfigurationStatus.ACCEPTED);

        // the follow-up snapshot must target the responding station only,
        // not every selected station once per accepted response
        var followUpCaptor = ArgumentCaptor.forClass(GetConfigurationTask.class);
        verify(invoker, times(1)).getConfiguration(any(), followUpCaptor.capture());
        assertEquals(Set.of("station-a"), followUpCaptor.getValue().getParams().getChargeBoxIdList());
    }

    /**
     * GetConfiguration was not there in OCPP 1.2. Therefore, no follow-up task for 1.2 stations
     */
    @Test
    public void changeConfiguration_noFollowUpForOcpp12() {
        var ocppProperties = mock(SteveProperties.Ocpp.class);
        when(steveProperties.getOcpp()).thenReturn(ocppProperties);
        when(ocppProperties.isOcttQuirksEnabled()).thenReturn(false);
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);

        var params = new ChangeConfigurationParams();
        params.selectStations("station");
        stationsAre(new ChargePointSelect(OcppProtocol.V_12_SOAP, "station", "http://station"));

        client.changeConfiguration(params);

        var changeTaskCaptor = ArgumentCaptor.forClass(ChangeConfigurationTask.class);
        verify(invoker).changeConfiguration(any(), changeTaskCaptor.capture());
        changeTaskCaptor.getValue().success("station", ConfigurationStatus.ACCEPTED);

        verify(invoker, never()).getConfiguration(any(), any());
        verify(taskStore, times(1)).add(any()); // only the ChangeConfiguration task
    }

    @Test
    public void exceptionForOneStation_doesNotAffectOthers() {
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);

        stationsAre(new ChargePointSelect(OcppProtocol.V_16_SOAP, "station-a"),
                    new ChargePointSelect(OcppProtocol.V_16_SOAP, "station-b"));

        // the order of the stations is not given. therefore, fail whichever comes first
        var processed = new ArrayList<String>();
        doAnswer(invocation -> {
            ChargePointSelect cps = invocation.getArgument(0);
            processed.add(cps.getChargeBoxId());
            if (processed.size() == 1) {
                throw new SteveException("cannot build request");
            }
            ClearCacheTask task = invocation.getArgument(1);
            task.success(cps.getChargeBoxId(), ClearCacheStatus.ACCEPTED);
            return null;
        }).when(invoker).clearCache(any(), any());

        var params = new MultipleChargePointSelect();
        params.selectStations("station-a", "station-b");
        client.clearCache(params);

        var taskCaptor = ArgumentCaptor.forClass(CommunicationTask.class);
        verify(taskStore).add(taskCaptor.capture());
        CommunicationTask<?, ?> task = taskCaptor.getValue();

        assertEquals(Set.of("station-a", "station-b"), Set.copyOf(processed));
        assertEquals("cannot build request", task.getResultMap().get(processed.get(0)).getErrorMessage());
        assertEquals("Accepted", task.getResultMap().get(processed.get(1)).getResponse());
        assertTrue(task.isFinished());
    }

    /**
     * An unknown or unreachable station is not skipped silently: it fails in the task, and the others are sent
     */
    @Test
    public void unknownStation_failsInTask() {
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, "known"));

        var params = new MultipleChargePointSelect();
        params.selectStations("unknown", "known");
        client.clearCache(params);

        var task = addedTask();
        verify(invoker).clearCache(eq(new ChargePointSelect(OcppProtocol.V_16_JSON, "known")), any());
        assertNotNull(task.getResultMap().get("unknown").getErrorMessage());
        assertNull(task.getResultMap().get("known").getErrorMessage());
    }

    /**
     * The chargeBoxId is used as it is, and is never parsed. See https://github.com/steve-community/steve/issues/2203
     */
    @Test
    public void separatorsInIds_areKept() {
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);
        var station = new ChargePointSelect(OcppProtocol.V_15_SOAP, "station;1", "http://station-1");
        stationsAre(station);

        var params = new MultipleChargePointSelect();
        params.selectStations("station;1", "station,2");
        client.clearCache(params);

        verify(chargePointService, atLeastOnce()).getChargePoints(any(OcppVersion.class), any(), eq(Set.of("station;1", "station,2")));
        verify(invoker).clearCache(eq(station), any());
    }

    @Test
    public void duplicateIds_areOneStation() {
        var params = new MultipleChargePointSelect();
        params.selectStations("station", "station");
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, "station"));
        client.clearCache(params);

        assertEquals(Set.of("station"), params.getChargeBoxIdList());
        assertEquals(Set.of("station"), addedTask().getResultMap().keySet());
    }

    @Test
    public void pendingStations_areAllowed() {
        var params = new MultipleChargePointSelect();
        params.selectStations("station");
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, "station"));
        client.clearCache(params);

        verify(chargePointService, atLeastOnce()).getChargePoints(any(OcppVersion.class), eq(List.of(RegistrationStatus.ACCEPTED, RegistrationStatus.PENDING)), any());
    }

    @Test
    public void remoteStopTransaction_doesNotAllowPendingStations() {
        var params = new RemoteStopTransactionParams();
        params.selectStations("station");
        params.setTransactionId(1);
        stationsAre(new ChargePointSelect(OcppProtocol.V_16_JSON, "station"));
        client.remoteStopTransaction(params);

        verify(chargePointService, atLeastOnce()).getChargePoints(any(OcppVersion.class), eq(List.of(RegistrationStatus.ACCEPTED)), any());
    }

    @Test
    public void singleStationOperation_rejectsMoreStations() {
        var params = new RemoteStopTransactionParams();
        params.selectStations("station-a", "station-b");
        params.setTransactionId(1);

        assertThrows(SteveException.BadRequest.class, () -> client.remoteStopTransaction(params));
        verifyNoInteractions(taskStore);
    }

    /**
     * API consumers rely on learning right away that none of the selected stations can be reached
     */
    @Test
    public void noEligibleStation_failsBeforeTaskIsStored() {
        var params = new MultipleChargePointSelect();
        params.selectStations("unknown");
        stationsAre();

        assertThrows(SteveException.BadRequest.class, () -> client.clearCache(params));
        verifyNoInteractions(taskStore, taskExecutor);
    }

    /**
     * The database compares chargeBoxIds case-insensitively and returns its own spelling. A station is only used if
     * its ID matches exactly, since the task knows the stations by the IDs as they were selected.
     */
    @Test
    public void caseMismatch_isNotEligible() {
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);
        when(chargePointService.getChargePoints(any(OcppVersion.class), any(), any())).thenAnswer(invocation ->
            invocation.getArgument(0) == OcppVersion.V_16
                ? List.of(new ChargePointSelect(OcppProtocol.V_16_SOAP, "CP1", "http://cp1"),
                          new ChargePointSelect(OcppProtocol.V_16_SOAP, "CP2", "http://cp2"))
                : List.of());

        var params = new MultipleChargePointSelect();
        params.selectStations("cp1", "CP2");
        client.clearCache(params);

        verify(invoker).clearCache(eq(new ChargePointSelect(OcppProtocol.V_16_SOAP, "CP2", "http://cp2")), any());
        verify(invoker, times(1)).clearCache(any(), any());
        var task = addedTask();
        assertEquals(List.of("cp1", "CP2"), List.copyOf(task.getResultMap().keySet()));
        assertNotNull(task.getResultMap().get("cp1").getErrorMessage());
    }

    /**
     * An empty filter would mean all stations for the lookup. Therefore, it must not reach it
     */
    @Test
    public void emptySelection_isRejectedBeforeLookup() {
        var params = new MultipleChargePointSelect();
        params.selectStations();

        assertThrows(SteveException.BadRequest.class, () -> client.clearCache(params));
        verifyNoInteractions(chargePointService, taskStore);
    }

    @Test
    public void reserveNow_storesNoReservationWithoutStation() {
        var params = new ReserveNowParams();
        params.selectStations("unknown");
        params.setConnectorId(1);
        params.setIdTag("tag");
        stationsAre();

        assertThrows(SteveException.BadRequest.class, () -> client.reserveNow(params));
        verifyNoInteractions(reservationRepository, taskStore);
    }

    @Test
    public void getLog_storesNoJobWithoutStation() {
        var params = new GetLogParams();
        params.selectStations("unknown");
        stationsAre();

        assertThrows(SteveException.BadRequest.class, () -> client.getLog(params));
        verifyNoInteractions(eventRepository, taskStore);
    }

    /**
     * Like the real lookup, only the requested ones of the known stations are returned, per OCPP version
     */
    private void stationsAre(ChargePointSelect... stations) {
        when(chargePointService.getChargePoints(any(OcppVersion.class), any(), any())).thenAnswer(invocation -> {
            OcppVersion version = invocation.getArgument(0);
            Collection<String> requested = invocation.getArgument(2);
            return Arrays.stream(stations)
                .filter(cps -> cps.getOcppProtocol().getVersion() == version)
                .filter(cps -> requested.contains(cps.getChargeBoxId()))
                .toList();
        });
    }

    private CommunicationTask<?, ?> addedTask() {
        var taskCaptor = ArgumentCaptor.forClass(CommunicationTask.class);
        verify(taskStore).add(taskCaptor.capture());
        return taskCaptor.getValue();
    }
}
