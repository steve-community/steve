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
import de.rwth.idsg.steve.web.dto.ocpp.MultipleChargePointSelect;
import ocpp.cp._2015._10.ClearCacheStatus;
import ocpp.cp._2015._10.ConfigurationStatus;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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

    @Test
    public void clearCache_storesTaskBeforeSchedulingIt() {
        var params = new MultipleChargePointSelect();
        params.setChargePointSelectList(List.of(new ChargePointSelect(OcppProtocol.V_16_JSON, "station")));
        when(taskStore.add(any(CommunicationTask.class))).thenReturn(42);

        int taskId = client.clearCache(params);

        var taskCaptor = ArgumentCaptor.forClass(CommunicationTask.class);
        InOrder order = inOrder(taskStore, taskExecutor);
        order.verify(taskStore).add(taskCaptor.capture());
        order.verify(taskExecutor).execute(any(Runnable.class));
        assertEquals(42, taskId);
    }

    @Test
    public void changeConfiguration_followUpQueriesOnlyTheRespondingStation() {
        var ocppProperties = mock(SteveProperties.Ocpp.class);
        when(steveProperties.getOcpp()).thenReturn(ocppProperties);
        when(ocppProperties.isOcttQuirksEnabled()).thenReturn(false);

        // process the scheduled communication on the calling thread
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);

        var params = new ChangeConfigurationParams();
        params.setChargePointSelectList(List.of(
            new ChargePointSelect(OcppProtocol.V_16_JSON, "station-a"),
            new ChargePointSelect(OcppProtocol.V_16_JSON, "station-b")));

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
        var stations = followUpCaptor.getValue().getParams().getChargePointSelectList()
            .stream()
            .map(ChargePointSelect::getChargeBoxId)
            .toList();
        assertEquals(List.of("station-a"), stations);
    }

    @Test
    public void exceptionForOneStation_doesNotAffectOthers() {
        ReflectionTestUtils.setField(client, "taskExecutor", directExecutor);

        var stationA = new ChargePointSelect(OcppProtocol.V_16_SOAP, "station-a");
        var stationB = new ChargePointSelect(OcppProtocol.V_16_SOAP, "station-b");

        // prepareAndCheck does not preserve the order of stations. therefore, fail whichever comes first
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
        params.setChargePointSelectList(List.of(stationA, stationB));
        client.clearCache(params);

        var taskCaptor = ArgumentCaptor.forClass(CommunicationTask.class);
        verify(taskStore).add(taskCaptor.capture());
        CommunicationTask<?, ?> task = taskCaptor.getValue();

        assertEquals(2, processed.size());
        assertEquals("cannot build request", task.getResultMap().get(processed.get(0)).getErrorMessage());
        assertEquals("Accepted", task.getResultMap().get(processed.get(1)).getResponse());
        assertTrue(task.isFinished());
    }
}
