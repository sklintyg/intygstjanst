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
package se.inera.intyg.intygstjanst.application.event;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.jms.JMSException;
import org.apache.activemq.command.ActiveMQTextMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClientException;
import se.inera.intyg.intygstjanst.application.event.service.CertificateEventDlqService;
import se.inera.intyg.intygstjanst.application.event.service.CertificateEventService;
import se.inera.intyg.intygstjanst.application.event.validator.CertificateEventValidator;
import se.inera.intyg.intygstjanst.infrastructure.logging.MdcHelper;

@ExtendWith(MockitoExtension.class)
class CertificateEventListenerServiceTest {

  @SuppressWarnings("unused")
  @Mock
  private MdcHelper mdcHelper;

  @Mock private CertificateEventService certificateEventStatisticsService;
  @Mock private CertificateEventDlqService certificateEventDlqService;
  @Mock private CertificateEventValidator certificateEventMessageValidator;

  @InjectMocks private CertificateEventListenerService certificateEventListenerService;

  private static final String CERTIFICATE_ID = "certificateId";
  private static final String MESSAGE_ID = "messageId";
  private static final String EVENT_TYPE = "eventType";
  private static final String EVENT_SENT = "certificate-sent";
  private static final String EVENT_SIGNED = "certificate-signed";
  private static final String EVENT_MESSAGE_SENT = "message-sent";

  @Test
  void shouldExitIfInputPropertiesDoNotValidate() {
    final var message = new ActiveMQTextMessage();
    certificateEventListenerService.processMessage(message);
    verifyNoInteractions(certificateEventStatisticsService);
  }

  @Test
  void shouldThrowIllegalStateExceptionWhenFalseResponseFromService() throws JMSException {
    final var message = new ActiveMQTextMessage();
    message.setStringProperty(EVENT_TYPE, EVENT_SIGNED);
    message.setStringProperty(CERTIFICATE_ID, CERTIFICATE_ID);

    when(certificateEventMessageValidator.validate(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);
    when(certificateEventStatisticsService.processEvent(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(false);

    assertThrows(
        IllegalStateException.class, () -> certificateEventListenerService.processMessage(message));
  }

  @Test
  void shouldThrowRestClientExceptionWhenRestClientExceptionFromService() throws JMSException {
    final var message = new ActiveMQTextMessage();
    message.setStringProperty(EVENT_TYPE, EVENT_SIGNED);
    message.setStringProperty(CERTIFICATE_ID, CERTIFICATE_ID);

    when(certificateEventMessageValidator.validate(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);
    when(certificateEventStatisticsService.processEvent(
            anyString(), anyString(), nullable(String.class)))
        .thenThrow(RestClientException.class);

    assertThrows(
        RestClientException.class, () -> certificateEventListenerService.processMessage(message));
    verifyNoInteractions(certificateEventDlqService);
  }

  @Test
  void shouldThrowIllegalStateExceptionWhenIllegalStateExceptionFromService() throws JMSException {
    final var message = new ActiveMQTextMessage();
    message.setStringProperty(EVENT_TYPE, EVENT_SENT);
    message.setStringProperty(CERTIFICATE_ID, CERTIFICATE_ID);

    when(certificateEventMessageValidator.validate(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);
    when(certificateEventStatisticsService.processEvent(
            anyString(), anyString(), nullable(String.class)))
        .thenThrow(IllegalStateException.class);

    assertThrows(
        IllegalStateException.class, () -> certificateEventListenerService.processMessage(message));
    verifyNoInteractions(certificateEventDlqService);
  }

  @Test
  void shouldSendToDeadLetterQueueWhenCertificateMissing() throws JMSException {
    final var message = new ActiveMQTextMessage();
    message.setStringProperty(EVENT_TYPE, EVENT_SIGNED);
    message.setStringProperty(CERTIFICATE_ID, CERTIFICATE_ID);
    message.setStringProperty(MESSAGE_ID, MESSAGE_ID);

    when(certificateEventMessageValidator.validate(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);
    final var cause = new RuntimeException();
    final var exception =
        new CertificateMissingException(EVENT_SIGNED, CERTIFICATE_ID, MESSAGE_ID, cause);
    when(certificateEventStatisticsService.processEvent(
            anyString(), anyString(), nullable(String.class)))
        .thenThrow(exception);

    assertDoesNotThrow(() -> certificateEventListenerService.processMessage(message));
    verify(certificateEventDlqService)
        .send(message, EVENT_SIGNED, CERTIFICATE_ID, MESSAGE_ID, exception);
  }

  @Test
  void shouldSendToDeadLetterQueueWhenNonRetryableEventException() throws JMSException {
    final var message = new ActiveMQTextMessage();
    message.setStringProperty(EVENT_TYPE, EVENT_SENT);
    message.setStringProperty(CERTIFICATE_ID, CERTIFICATE_ID);
    message.setStringProperty(MESSAGE_ID, MESSAGE_ID);

    when(certificateEventMessageValidator.validate(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);
    final var exception =
        new NonRetryableEventException("Non-retryable event", new RuntimeException());
    when(certificateEventStatisticsService.processEvent(
            anyString(), anyString(), nullable(String.class)))
        .thenThrow(exception);

    assertDoesNotThrow(() -> certificateEventListenerService.processMessage(message));
    verify(certificateEventDlqService)
        .send(message, EVENT_SENT, CERTIFICATE_ID, MESSAGE_ID, exception);
  }

  @Test
  void shouldNotThrowExceptionIfIllegalArgumentExceptionFromService() throws JMSException {
    final var message = new ActiveMQTextMessage();
    message.setStringProperty(EVENT_TYPE, EVENT_SIGNED);
    message.setStringProperty(CERTIFICATE_ID, CERTIFICATE_ID);
    message.setStringProperty(MESSAGE_ID, MESSAGE_ID);

    when(certificateEventMessageValidator.validate(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);
    when(certificateEventStatisticsService.processEvent(
            anyString(), anyString(), nullable(String.class)))
        .thenThrow(IllegalArgumentException.class);

    assertDoesNotThrow(() -> certificateEventListenerService.processMessage(message));
  }

  @Test
  void shouldNotThrowExceptionIfSuccessfulMessageDelivery() throws JMSException {
    final var message = new ActiveMQTextMessage();
    message.setStringProperty(EVENT_TYPE, EVENT_MESSAGE_SENT);
    message.setStringProperty(CERTIFICATE_ID, CERTIFICATE_ID);

    when(certificateEventMessageValidator.validate(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);
    when(certificateEventStatisticsService.processEvent(
            anyString(), anyString(), nullable(String.class)))
        .thenReturn(true);

    assertDoesNotThrow(() -> certificateEventListenerService.processMessage(message));
  }
}
