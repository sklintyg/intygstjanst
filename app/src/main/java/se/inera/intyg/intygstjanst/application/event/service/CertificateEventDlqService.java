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

import jakarta.jms.Message;
import jakarta.jms.TextMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.stereotype.Service;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties;

@Service
@Slf4j
@RequiredArgsConstructor
public class CertificateEventDlqService {

  private final JmsTemplate jmsTemplate;
  private final AppProperties appProperties;

  public void send(
      Message original, String eventType, String certificateId, String messageId, Throwable e) {
    log.error(
        "Sending certificate event '{}' for certificateId '{}' and messageId '{}' to DLQ '{}'.",
        eventType,
        certificateId,
        messageId,
        appProperties.jms().certificateEventDlq(),
        e);

    jmsTemplate.send(
        appProperties.jms().certificateEventDlq(),
        session -> {
          final var copy = session.createTextMessage(((TextMessage) original).getText());
          final var propertyNames = original.getPropertyNames();
          while (propertyNames.hasMoreElements()) {
            final var propertyName = (String) propertyNames.nextElement();
            if (!propertyName.startsWith("JMSX")) {
              copy.setObjectProperty(propertyName, original.getObjectProperty(propertyName));
            }
          }
          copy.setStringProperty("dlqDeliveryFailureCause", e.getCause().getMessage());
          copy.setStringProperty("dlqOriginalJmsMessageId", original.getJMSMessageID());
          copy.setStringProperty("dlqOriginalDestination", original.getJMSDestination().toString());
          return copy;
        });
  }
}
