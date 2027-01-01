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

import com.google.common.util.concurrent.Striped;
import de.rwth.idsg.steve.SteveException;
import de.rwth.idsg.steve.config.MessagingConfiguration;
import de.rwth.idsg.steve.messaging.Messaging;
import de.rwth.idsg.steve.ocpp.CommunicationTask;
import de.rwth.idsg.steve.ocpp.ws.FutureResponseContextStore;
import de.rwth.idsg.steve.ocpp.ws.SessionContextStoreHolder;
import de.rwth.idsg.steve.ocpp.ws.TypeStore;
import de.rwth.idsg.steve.ocpp.ws.WebSocketLogger;
import de.rwth.idsg.steve.ocpp.ws.data.CommunicationContext;
import de.rwth.idsg.steve.ocpp.ws.data.FutureResponseContext;
import de.rwth.idsg.steve.repository.ChargePointRepository;
import de.rwth.idsg.steve.repository.TaskStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.concurrent.locks.Lock;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 27.03.2015
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutgoingPipeline implements Messaging.Out.Consumer, Messaging.OutCall.Consumer {

    /**
     * API contract: the client relies on these exact texts to know that nothing was sent for its request.
     */
    static final String OBSOLETE_COMMAND = "Obsolete command: a command with a higher commandSequence was already sent to this station. Nothing was sent.";
    static final String DUPLICATE_COMMAND = "Duplicate command: a command with this commandSequence was already sent to this station.";

    private final TaskStore taskStore;
    private final SessionContextStoreHolder sessionContextStoreHolder;
    private final FutureResponseContextStore futureResponseContextStore;
    private final ChargePointRepository chargePointRepository;

    private final Striped<Lock> commandSequenceLocks = Striped.lock(128);

    @ServiceActivator(inputChannel = MessagingConfiguration.OUT_CHANNEL)
    @Override
    public void processOut(Message<CommunicationContext.Out> message) {
        var outMsg = message.getPayload();
        var version = outMsg.protocol().getVersion();
        var chargeBoxId = outMsg.chargeBoxId();
        var webSocketSessionId = outMsg.webSocketSessionId();

        // Retrieve session by id
        var sessionStore = sessionContextStoreHolder.getOrCreate(version);
        var session = sessionStore.getSession(chargeBoxId, webSocketSessionId);

        sendOut(outMsg, session);
    }

    /**
     * For outgoing CALLs, triggered by the user.
     * Uses a store-before-send strategy to close response-correlation races.
     * If transport sending fails, the stored context is rolled back immediately.
     */
    @ServiceActivator(inputChannel = MessagingConfiguration.OUT_CALL_CHANNEL)
    @Override
    public void processOutCall(Message<CommunicationContext.OutCall> message) {
        var outWithCall = message.getPayload();

        // Reconstruct CommunicationTask from its UUID
        var task = taskStore.get(outWithCall.taskUuid());

        if (task.getCommandSequence() == null) {
            dispatch(outWithCall, task);
            return;
        }

        // Calls reach this point in any order. Checking the sequence and sending must not be interleaved with another
        // ordered command of the same station.
        // shortcut: orders within one JVM, like the queues and WebSocket sessions; needs a shared lock once SteVe is clustered
        Lock lock = commandSequenceLocks.get(outWithCall.chargeBoxId());
        lock.lock();
        try {
            dispatch(outWithCall, task);
        } finally {
            lock.unlock();
        }
    }

    private void dispatch(CommunicationContext.OutCall outWithCall, CommunicationTask<?, ?> task) {
        String webSocketSessionId = null;
        boolean responseContextStored = false;

        try {
            // Pick a session to send
            var sessionStore = sessionContextStoreHolder.getOrCreate(outWithCall.protocol().getVersion());
            var session = sessionStore.getSession(outWithCall.chargeBoxId());
            webSocketSessionId = session.getId();

            // Construct a response context before send
            var typeStore = TypeStore.getTypeStore(outWithCall.protocol().getVersion());
            var responseClass = typeStore.findResponseClass(outWithCall.ocppAction());
            var frc = new FutureResponseContext(task, responseClass);

            // 1. Store the response context for later lookup.
            futureResponseContextStore.add(
                webSocketSessionId,
                outWithCall.ocppMessageId(),
                frc
            );
            responseContextStored = true;

            // 2. Stored before sending: after a crash in between, the number counts as sent
            checkCommandSequence(outWithCall.chargeBoxId(), task.getCommandSequence());

            // 3. Send the payload via WebSocket
            if (!sendOutCall(outWithCall, session)) {
                throw new SteveException("OCPP CALL failed");
            }
        } catch (RuntimeException e) {
            if (responseContextStored) {
                futureResponseContextStore.poll(webSocketSessionId, outWithCall.ocppMessageId());
            }
            task.failed(outWithCall.chargeBoxId(), e);
            throw e;
        }
    }

    private void checkCommandSequence(String chargeBoxId, @Nullable Long commandSequence) {
        if (commandSequence == null || chargePointRepository.advanceCommandSequence(chargeBoxId, commandSequence)) {
            return;
        }
        Long lastSent = chargePointRepository.getCommandSequence(chargeBoxId);
        log.warn("Refused command {} for chargeBoxId '{}': the last one sent is {}", commandSequence, chargeBoxId, lastSent);
        if (lastSent == null) {
            throw new SteveException("The commandSequence of chargeBoxId '%s' could not be stored", chargeBoxId);
        }
        throw new SteveException(commandSequence < lastSent ? OBSOLETE_COMMAND : DUPLICATE_COMMAND);
    }

    // -------------------------------------------------------------------------
    // Actual sending over WebSocket
    // -------------------------------------------------------------------------

    private static void sendOut(CommunicationContext.Out outMsg,  @Nullable WebSocketSession session) {
        String outgoingString = outMsg.ocppPayload();
        String chargeBoxId = outMsg.chargeBoxId();
        String webSocketSessionId = outMsg.webSocketSessionId();

        // https://github.com/steve-community/steve/issues/1914
        if (session == null || !session.isOpen()) {
            WebSocketLogger.willNotSend(chargeBoxId, webSocketSessionId, outgoingString);
            return;
        }

        WebSocketLogger.sending(chargeBoxId, session, outgoingString);
        TextMessage out = new TextMessage(outgoingString);
        try {
            session.sendMessage(out);
        } catch (IOException e) {
            // Just log. We cannot do anything else when we could not reply with a response.
            log.error("Could not send the outgoing response message", e);
        }
    }

    /**
     * Return value is used by callers to decide whether they must rollback any pre-send bookkeeping.
     * Outgoing CALL failures are surfaced as exceptions to avoid silently keeping invalid correlation state.
     *
     * @return whether the message was actually sent or not
     */
    private static boolean sendOutCall(CommunicationContext.OutCall outMsg, WebSocketSession session) {
        String outgoingString = outMsg.ocppPayload();
        String chargeBoxId = outMsg.chargeBoxId();
        String webSocketSessionId = session.getId();

        // https://github.com/steve-community/steve/issues/1914
        if (!session.isOpen()) {
            WebSocketLogger.willNotSend(chargeBoxId, webSocketSessionId, outgoingString);
            return false;
        }

        WebSocketLogger.sending(chargeBoxId, session, outgoingString);
        TextMessage out = new TextMessage(outgoingString);
        try {
            session.sendMessage(out);
            return true;
        } catch (IOException e) {
            // Do NOT swallow exceptions for outgoing CALLs.
            throw new SteveException("OCPP CALL failed", e);
        }
    }
}
