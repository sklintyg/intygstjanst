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

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientResponseException;
import se.inera.intyg.common.support.facade.model.metadata.CertificateMetadata;
import se.inera.intyg.intygstjanst.application.certificate.service.StatisticsService;
import se.inera.intyg.intygstjanst.application.event.CertificateMissingException;
import se.inera.intyg.intygstjanst.application.event.NonRetryableEventException;
import se.inera.intyg.intygstjanst.application.sickleave.services.HandleSickLeaveService;
import se.inera.intyg.intygstjanst.infrastructure.csintegration.CSIntegrationService;

@Service
@Slf4j
@RequiredArgsConstructor
public class CertificateEventService {

  private final StatisticsService statisticsService;
  private final CSIntegrationService csIntegrationService;
  private final CertificateEventSendService certificateEventSendService;
  private final CertificateEventRevokeService certificateEventRevokeService;
  private final CertificateEventSendMessageService certificateEventSendMessageService;
  private final HandleSickLeaveService handleSickleaveService;

  private static final String CERTIFICATE_REVOKED = "certificate-revoked";
  private static final String CERTIFICATE_SIGNED = "certificate-signed";
  private static final String CERTIFICATE_SENT = "certificate-sent";
  private static final String MESSAGE_SENT = "message-sent";

  @Transactional
  public boolean processEvent(String eventType, String certificateId, String messageId) {

    CertificateMetadata metadata;

    try {
      metadata = csIntegrationService.getCertificateMetadata(certificateId);
    } catch (RestClientResponseException e) {
      throw mapRestClientException(eventType, certificateId, messageId, e);
    }

    if (metadata.isTestCertificate()) {
      log.info(
          "Not processing event of type '{}' for certificate with id '{}' since it is test indicated",
          eventType,
          certificateId);
      return true;
    }

    return switch (eventType) {
      case CERTIFICATE_SIGNED -> created(certificateId);
      case CERTIFICATE_REVOKED -> revoked(certificateId);
      case CERTIFICATE_SENT -> sent(certificateId);
      case MESSAGE_SENT -> messageSent(messageId);
      default ->
          throw new IllegalArgumentException(
              String.format(
                  "Invalid eventType '%s' received for certificate '%s' and message '%s'.",
                  eventType, certificateId, messageId));
    };
  }

  private boolean created(String certificateId) {
    final var response = csIntegrationService.getCertificateXmlResponse(certificateId);
    final var certificateXml = decodeXml(response.getXml());
    handleSickleaveService.created(response);
    return statisticsService.created(
        certificateXml,
        certificateId,
        response.getCertificateType(),
        response.getUnit().getUnitId());
  }

  private boolean revoked(String certificateId) {
    final var response = csIntegrationService.getCertificateXmlResponse(certificateId);
    final var certificateXml = decodeXml(response.getXml());
    if (response.getRecipient() != null && response.getRecipient().getSent() != null) {
      certificateEventRevokeService.revoke(response, certificateXml);
    }
    handleSickleaveService.revoked(response);
    return statisticsService.revoked(
        certificateXml,
        certificateId,
        response.getCertificateType(),
        response.getUnit().getUnitId());
  }

  private boolean sent(String certificateId) {
    final var response = csIntegrationService.getCertificateXmlResponse(certificateId);
    certificateEventSendService.send(response, decodeXml(response.getXml()));
    return statisticsService.sent(
        certificateId,
        response.getCertificateType(),
        response.getUnit().getUnitId(),
        response.getRecipient().getId());
  }

  private boolean messageSent(String messageId) {
    final var response = csIntegrationService.getMessageXmlResponse(messageId);
    final var messageXml = decodeXml(response.getXml());
    certificateEventSendMessageService.sendMessage(messageXml);
    return true;
  }

  private String decodeXml(String xmlBase64Encoded) {
    return new String(Base64.getDecoder().decode(xmlBase64Encoded), StandardCharsets.UTF_8);
  }

  private RuntimeException mapRestClientException(
      String eventType, String certificateId, String messageId, RestClientResponseException e) {
    if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
      return new CertificateMissingException(eventType, certificateId, messageId, e);
    }
    if (e.getStatusCode().isSameCodeAs(HttpStatus.BAD_REQUEST)) {
      if (!csIntegrationService.certificateExists(certificateId)) {
        return new CertificateMissingException(eventType, certificateId, messageId, e);
      }
      return new NonRetryableEventException(
          "Error requesting metadata for certificateId '%s' while processing event '%s' with messageId '%s'"
              .formatted(certificateId, eventType, messageId),
          e);
    }
    return e;
  }
}
