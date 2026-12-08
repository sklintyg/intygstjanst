/*
 * Copyright (C) 2026 Inera AB (http://www.inera.se)
 *
 * This file is part of sklintyg (https://github.com/sklintyg).
 *
 * sklintyg is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * sklintyg is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package se.inera.intyg.intygstjanst.application.event.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import org.apache.activemq.command.ActiveMQQueue;
import org.apache.activemq.command.ActiveMQTextMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.core.MessageCreator;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties;
import se.inera.intyg.intygstjanst.infrastructure.logging.MdcLogConstants;

@ExtendWith(MockitoExtension.class)
class CertificateEventDlqServiceTest {

  private static final String DLQ = "ActiveMQ.DLQ";
  private static final String EVENT_TYPE = "certificate-sent";
  private static final String CERTIFICATE_ID = "certificateId";
  private static final String MESSAGE_ID = "messageId";
  private static final String SESSION_ID = "sessionId";
  private static final String TRACE_ID = "traceId";
  private static final RuntimeException FAILURE_CAUSE = new RuntimeException("processing failed");
  private static final RuntimeException FAILURE_EXCEPTION =
      new RuntimeException("event processing failed", FAILURE_CAUSE);

  @Mock private JmsTemplate jmsTemplate;
  @Mock private AppProperties appProperties;

  @InjectMocks private CertificateEventDlqService certificateEventDlqService;

  @BeforeEach
  void setup() {
    when(appProperties.jms())
        .thenReturn(new AppProperties.Jms("stats", "internal", "event", DLQ, true));
  }

  @Test
  void shouldSendToConfiguredDlq() {
    certificateEventDlqService.send(
        new ActiveMQTextMessage(), EVENT_TYPE, CERTIFICATE_ID, MESSAGE_ID, FAILURE_EXCEPTION);

    verify(jmsTemplate).send(eq(DLQ), any(MessageCreator.class));
  }

  @Test
  void shouldCopyEventPropertiesAndMdcWhenPresent() throws Exception {
    final var source = new ActiveMQTextMessage();
    source.setStringProperty(MdcLogConstants.SESSION_ID_KEY, SESSION_ID);
    source.setStringProperty(MdcLogConstants.TRACE_ID_KEY, TRACE_ID);

    final var created = invokeMessageCreator(source, MESSAGE_ID);

    assertEquals(EVENT_TYPE, created.getStringProperty("eventType"));
    assertEquals(CERTIFICATE_ID, created.getStringProperty("certificateId"));
    assertEquals(MESSAGE_ID, created.getStringProperty("messageId"));
    assertEquals(SESSION_ID, created.getStringProperty(MdcLogConstants.SESSION_ID_KEY));
    assertEquals(TRACE_ID, created.getStringProperty(MdcLogConstants.TRACE_ID_KEY));
    assertEquals("payload", created.getText());
    assertEquals(FAILURE_CAUSE.getMessage(), created.getStringProperty("dlqDeliveryFailureCause"));
    assertEquals("ID:original-message-id", created.getStringProperty("dlqOriginalJmsMessageId"));
    assertEquals("queue://source-queue", created.getStringProperty("dlqOriginalDestination"));
  }

  @Test
  void shouldOmitMessageIdWhenNull() throws Exception {
    final var created = invokeMessageCreator(new ActiveMQTextMessage(), null);

    assertEquals(EVENT_TYPE, created.getStringProperty("eventType"));
    assertEquals(CERTIFICATE_ID, created.getStringProperty("certificateId"));
    assertFalse(created.propertyExists("messageId"));
  }

  @Test
  void shouldOmitMdcPropertiesWhenAbsentOnSource() throws Exception {
    final var created = invokeMessageCreator(new ActiveMQTextMessage(), MESSAGE_ID);

    assertEquals(MESSAGE_ID, created.getStringProperty("messageId"));
    assertFalse(created.propertyExists(MdcLogConstants.SESSION_ID_KEY));
    assertFalse(created.propertyExists(MdcLogConstants.TRACE_ID_KEY));
  }

  private TextMessage invokeMessageCreator(ActiveMQTextMessage source, String messageId)
      throws Exception {
    final var messageCreator = ArgumentCaptor.forClass(MessageCreator.class);
    final var session = mock(Session.class);
    final var created = new ActiveMQTextMessage();
    when(session.createTextMessage("payload")).thenReturn(created);
    created.setText("payload");

    source.setText("payload");
    source.setStringProperty("eventType", EVENT_TYPE);
    source.setStringProperty("certificateId", CERTIFICATE_ID);
    if (messageId != null) {
      source.setStringProperty("messageId", messageId);
    }
    source.setJMSMessageID("original-message-id");
    source.setJMSDestination(new ActiveMQQueue("source-queue"));

    certificateEventDlqService.send(
        source, EVENT_TYPE, CERTIFICATE_ID, messageId, FAILURE_EXCEPTION);

    verify(jmsTemplate).send(eq(DLQ), messageCreator.capture());
    return (TextMessage) messageCreator.getValue().createMessage(session);
  }
}
