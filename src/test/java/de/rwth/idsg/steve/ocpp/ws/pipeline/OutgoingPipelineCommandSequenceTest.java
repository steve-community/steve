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
package de.rwth.idsg.steve.ocpp.ws.pipeline;

import de.rwth.idsg.steve.SteveException;
import de.rwth.idsg.steve.ocpp.CommunicationTask;
import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.ws.FutureResponseContextStore;
import de.rwth.idsg.steve.ocpp.ws.SessionContextStore;
import de.rwth.idsg.steve.ocpp.ws.SessionContextStoreHolder;
import de.rwth.idsg.steve.ocpp.ws.data.CommunicationContext;
import de.rwth.idsg.steve.repository.ChargePointRepository;
import de.rwth.idsg.steve.repository.TaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class OutgoingPipelineCommandSequenceTest {

    private final TaskStore taskStore = mock(TaskStore.class);
    private final SessionContextStoreHolder sessionStoreHolder = mock(SessionContextStoreHolder.class);
    private final SessionContextStore sessionStore = mock(SessionContextStore.class);
    private final ChargePointRepository repository = mock(ChargePointRepository.class);
    private final ExecutorService executor = Executors.newFixedThreadPool(8);

    /**
     * Stands in for the database: survives a new pipeline instance.
     */
    private final Map<String, Long> stored = new ConcurrentHashMap<>();
    private final Map<UUID, CommunicationTask> tasks = new ConcurrentHashMap<>();
    private final List<String> sent = Collections.synchronizedList(new ArrayList<>());

    private OutgoingPipeline pipeline = newPipeline();

    @BeforeEach
    public void setup() throws IOException {
        when(taskStore.get(any(UUID.class))).thenAnswer(i -> tasks.get(i.<UUID>getArgument(0)));
        when(sessionStoreHolder.getOrCreate(any())).thenReturn(sessionStore);
        connect("station-a");
        connect("station-b");
        when(repository.advanceCommandSequence(anyString(), anyLong())).thenAnswer(i -> {
            String id = i.getArgument(0);
            long next = i.getArgument(1);
            synchronized (stored) {
                Long last = stored.get(id);
                if (last != null && next <= last) {
                    return false;
                }
                stored.put(id, next);
                return true;
            }
        });
        when(repository.getCommandSequence(anyString())).thenAnswer(i -> stored.get(i.<String>getArgument(0)));
    }

    @AfterEach
    public void tearDown() {
        executor.shutdownNow();
    }

    @Test
    public void olderCommandArrivingLateIsRefused() {
        send("station-a", 11L);
        var e = assertThrows(SteveException.class, () -> send("station-a", 10L));

        assertEquals(OutgoingPipeline.OBSOLETE_COMMAND, e.getMessage());
        assertEquals(List.of("station-a:11"), sent);
    }

    @Test
    public void sameNumberIsNotSentTwice() {
        send("station-a", 11L);
        var e = assertThrows(SteveException.class, () -> send("station-a", 11L));

        assertEquals(OutgoingPipeline.DUPLICATE_COMMAND, e.getMessage());
        assertEquals(List.of("station-a:11"), sent);
    }

    @Test
    public void olderCommandIsStillRefusedAfterRestart() {
        send("station-a", 11L);
        pipeline = newPipeline();

        assertThrows(SteveException.class, () -> send("station-a", 10L));
        send("station-a", 12L);

        assertEquals(List.of("station-a:11", "station-a:12"), sent);
    }

    @Test
    public void stationsAreIndependentAndUnnumberedCommandsAreNotOrdered() {
        send("station-a", 11L);
        send("station-b", 5L);
        send("station-a", null);
        assertThrows(SteveException.class, () -> send("station-a", 10L));

        assertEquals(List.of("station-a:11", "station-b:5", "station-a:null"), sent);
    }

    @Test
    public void nothingIsSentWhenTheNumberCannotBeStored() {
        when(repository.advanceCommandSequence(anyString(), anyLong())).thenThrow(new IllegalStateException("db"));

        assertThrows(IllegalStateException.class, () -> send("station-a", 11L));
        assertEquals(List.of(), sent);
    }

    @Test
    public void aFailedSendKeepsItsNumber() throws IOException {
        var session = sessionStore.getSession("station-a");
        doThrow(new IOException("broken")).when(session).sendMessage(any());

        assertThrows(SteveException.class, () -> send("station-a", 11L));
        connect("station-a");
        assertThrows(SteveException.class, () -> send("station-a", 10L));
        send("station-a", 12L);

        assertEquals(List.of("station-a:12"), sent);
    }

    @Test
    public void newerCommandCannotOvertakeOneThatIsBeingSent() throws Exception {
        var sending = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var session = sessionStore.getSession("station-a");
        doAnswer(i -> {
            String payload = i.<TextMessage>getArgument(0).getPayload();
            if (payload.equals("station-a:10")) {
                sending.countDown();
                release.await(5, TimeUnit.SECONDS);
            }
            sent.add(payload);
            return null;
        }).when(session).sendMessage(any());

        var older = executor.submit(() -> send("station-a", 10L));
        assertTrue(sending.await(5, TimeUnit.SECONDS));
        var newer = executor.submit(() -> send("station-a", 11L));
        Thread.sleep(200);
        send("station-a", null); // an unordered command does not wait
        assertEquals(List.of("station-a:null"), sent);
        release.countDown();
        older.get(5, TimeUnit.SECONDS);
        newer.get(5, TimeUnit.SECONDS);

        assertEquals(List.of("station-a:null", "station-a:10", "station-a:11"), sent);
    }

    @Test
    public void concurrentCommandsAreSentInOrderOrRefused() throws Exception {
        var numbers = new ArrayList<>(LongStream.rangeClosed(1, 500).boxed().toList());
        Collections.shuffle(numbers, new Random(4));

        var results = numbers.stream().map(n -> executor.submit(() -> send("station-a", n))).toList();
        for (var result : results) {
            try {
                result.get(10, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                assertEquals(OutgoingPipeline.OBSOLETE_COMMAND, e.getCause().getMessage());
            }
        }

        var order = sent.stream().map(s -> Long.parseLong(s.split(":")[1])).toList();
        assertEquals(order.stream().sorted().toList(), order);
        assertEquals(500L, order.getLast());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private OutgoingPipeline newPipeline() {
        return new OutgoingPipeline(taskStore, sessionStoreHolder, mock(FutureResponseContextStore.class), repository);
    }

    private void connect(String chargeBoxId) throws IOException {
        var session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("session-" + chargeBoxId);
        when(session.isOpen()).thenReturn(true);
        doAnswer(i -> sent.add(i.<TextMessage>getArgument(0).getPayload())).when(session).sendMessage(any());
        when(sessionStore.getSession(chargeBoxId)).thenReturn(session);
    }

    private void send(String chargeBoxId, Long sequence) {
        var uuid = UUID.randomUUID();
        var task = mock(CommunicationTask.class);
        when(task.getCommandSequence()).thenReturn(sequence);
        tasks.put(uuid, task);
        pipeline.processOutCall(MessageBuilder.withPayload(new CommunicationContext.OutCall(
            chargeBoxId, OcppProtocol.V_16_JSON, uuid, chargeBoxId + ":" + sequence, "SetChargingProfile", uuid.toString()
        )).build());
    }
}
