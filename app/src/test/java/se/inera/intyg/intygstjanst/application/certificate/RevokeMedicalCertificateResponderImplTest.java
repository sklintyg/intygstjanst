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
package se.inera.intyg.intygstjanst.application.certificate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBElement;
import jakarta.xml.bind.Unmarshaller;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import javax.xml.transform.stream.StreamSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;
import org.w3.wsaddressing10.AttributedURIType;
import se.inera.ifv.insuranceprocess.healthreporting.revokemedicalcertificateresponder.v1.RevokeMedicalCertificateRequestType;
import se.inera.ifv.insuranceprocess.healthreporting.revokemedicalcertificateresponder.v1.RevokeMedicalCertificateResponseType;
import se.inera.ifv.insuranceprocess.healthreporting.v2.ErrorIdEnum;
import se.inera.ifv.insuranceprocess.healthreporting.v2.ResultCodeEnum;
import se.inera.intyg.common.support.integration.module.exception.CertificateRevokedException;
import se.inera.intyg.common.support.integration.module.exception.InvalidCertificateException;
import se.inera.intyg.common.support.model.CertificateState;
import se.inera.intyg.intygstjanst.application.certificate.service.CertificateSenderService;
import se.inera.intyg.intygstjanst.application.certificate.service.CertificateService;
import se.inera.intyg.intygstjanst.application.certificate.service.RevocationForwardingPolicy;
import se.inera.intyg.intygstjanst.application.certificate.service.StatisticsService;
import se.inera.intyg.intygstjanst.application.sickleave.services.SjukfallCertificateService;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties;
import se.inera.intyg.intygstjanst.infrastructure.logging.HashUtility;
import se.inera.intyg.intygstjanst.infrastructure.logging.MonitoringLogService;
import se.inera.intyg.intygstjanst.infrastructure.persistence.model.dao.Certificate;
import se.inera.intyg.intygstjanst.infrastructure.persistence.model.dao.CertificateStateHistoryEntry;
import se.inera.intyg.schemas.contract.Personnummer;

@ExtendWith(MockitoExtension.class)
class RevokeMedicalCertificateResponderImplTest {

  private static final String CERTIFICATE_ID = "intygs-id-1234567890";
  private static final Personnummer PERSONNUMMER =
      Personnummer.createPersonnummer("19121212-1212").orElseThrow();
  private static final String FKASSA = "FKASSA";
  private static final String TRANSP = "TRANSP";

  private static final AttributedURIType ADDRESS = new AttributedURIType();

  @Mock private CertificateSenderService certificateSenderService;

  @Mock private MonitoringLogService monitoringLogService;

  @Mock private CertificateService certificateService;

  @Mock private StatisticsService statisticsService;

  @Mock private SjukfallCertificateService sjukfallCertificateService;

  @Mock private RevocationForwardingPolicy revocationForwardingPolicy;

  @Spy
  private HashUtility hashUtility =
      new HashUtility(
          new AppProperties(
              null, null, null, null, null, null, new AppProperties.Security("salt"), null, null));

  @InjectMocks private RevokeMedicalCertificateResponderImpl responder;

  @BeforeEach
  void setup() {
    // no field injection needed — hashUtility initialized with salt directly
  }

  private RevokeMedicalCertificateRequestType cachedRevokeRequest;

  private RevokeMedicalCertificateRequestType revokeRequest() throws Exception {
    if (cachedRevokeRequest == null) {
      JAXBContext jaxbContext = JAXBContext.newInstance(RevokeMedicalCertificateRequestType.class);
      Unmarshaller unmarshaller = jaxbContext.createUnmarshaller();
      JAXBElement<RevokeMedicalCertificateRequestType> request =
          unmarshaller.unmarshal(
              new StreamSource(
                  new ClassPathResource(
                          "revoke-medical-certificate/revoke-medical-certificate-request.xml")
                      .getInputStream()),
              RevokeMedicalCertificateRequestType.class);
      cachedRevokeRequest = request.getValue();
    }
    return cachedRevokeRequest;
  }

  @Test
  void testRevokeCertificateWhichWasAlreadySentToTransportstyrelsen() throws Exception {

    Certificate certificate = new Certificate(CERTIFICATE_ID);
    CertificateStateHistoryEntry historyEntry =
        new CertificateStateHistoryEntry(TRANSP, CertificateState.SENT, LocalDateTime.now());
    certificate.setStates(Collections.singletonList(historyEntry));

    when(certificateService.revokeCertificate(PERSONNUMMER, CERTIFICATE_ID))
        .thenReturn(certificate);

    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, revokeRequest());

    verify(certificateSenderService)
        .sendCertificateRevocation(certificate, TRANSP, revokeRequest().getRevoke());

    assertEquals(ResultCodeEnum.OK, response.getResult().getResultCode());
    Mockito.verify(certificateService, Mockito.times(1))
        .revokeCertificateForStatistics(certificate);
    Mockito.verify(sjukfallCertificateService, Mockito.only()).revoked(certificate);
  }

  @Test
  void testRevokeCertificateWhichWasNotSentToTransportstyrelsen() throws Exception {

    Certificate certificate = new Certificate(CERTIFICATE_ID);

    when(certificateService.revokeCertificate(PERSONNUMMER, CERTIFICATE_ID))
        .thenReturn(certificate);

    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, revokeRequest());

    verify(certificateSenderService, Mockito.never())
        .sendCertificateRevocation(certificate, TRANSP, revokeRequest().getRevoke());

    assertEquals(ResultCodeEnum.OK, response.getResult().getResultCode());
    Mockito.verify(certificateService, times(1)).revokeCertificateForStatistics(certificate);
    Mockito.verify(sjukfallCertificateService, Mockito.only()).revoked(certificate);
  }

  @Test
  void shouldNotForwardRevocationWhenForwardingIsSuppressed() throws Exception {

    Certificate certificate = new Certificate(CERTIFICATE_ID);
    certificate.setType("fk7263");
    certificate.setTypeVersion("1.0");
    certificate.setStates(
        List.of(
            new CertificateStateHistoryEntry(FKASSA, CertificateState.SENT, LocalDateTime.now()),
            new CertificateStateHistoryEntry(TRANSP, CertificateState.SENT, LocalDateTime.now())));

    when(certificateService.revokeCertificate(PERSONNUMMER, CERTIFICATE_ID))
        .thenReturn(certificate);
    when(revocationForwardingPolicy.isForwardingSuppressed("fk7263", "1.0")).thenReturn(true);

    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, revokeRequest());

    assertEquals(ResultCodeEnum.OK, response.getResult().getResultCode());
    Mockito.verifyNoInteractions(certificateSenderService);
    verify(certificateService, times(1)).revokeCertificateForStatistics(certificate);
    verify(sjukfallCertificateService, Mockito.only()).revoked(certificate);
  }

  @Test
  void shouldForwardRevocationToForsakringskassanWhenForwardingIsNotSuppressed() throws Exception {

    Certificate certificate = new Certificate(CERTIFICATE_ID);
    CertificateStateHistoryEntry historyEntry =
        new CertificateStateHistoryEntry(FKASSA, CertificateState.SENT, LocalDateTime.now());
    certificate.setStates(Collections.singletonList(historyEntry));

    when(certificateService.revokeCertificate(PERSONNUMMER, CERTIFICATE_ID))
        .thenReturn(certificate);

    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, revokeRequest());

    assertEquals(ResultCodeEnum.OK, response.getResult().getResultCode());
    verify(certificateSenderService, times(1))
        .sendCertificateRevocation(certificate, FKASSA, revokeRequest().getRevoke());
  }

  @Test
  void testRevokeUnknownCertificate() throws Exception {
    final var pnr = hashUtility.hash(PERSONNUMMER.getPersonnummer());
    when(certificateService.revokeCertificate(PERSONNUMMER, CERTIFICATE_ID))
        .thenThrow(new InvalidCertificateException(CERTIFICATE_ID, pnr));

    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, revokeRequest());

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(
        "No certificate 'intygs-id-1234567890' found to revoke for patient '"
            + hashUtility.hash(PERSONNUMMER.getPersonnummer())
            + "'.",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
  }

  @Test
  void testRevokeAlreadyRevokedCertificate() throws Exception {
    when(certificateService.revokeCertificate(PERSONNUMMER, CERTIFICATE_ID))
        .thenThrow(new CertificateRevokedException(CERTIFICATE_ID));

    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, revokeRequest());

    assertEquals(ResultCodeEnum.INFO, response.getResult().getResultCode());
    assertEquals(
        "Certificate 'intygs-id-1234567890' is already revoked.",
        response.getResult().getInfoText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknadPatient() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getLakarutlatande().setPatient(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No Patient element found!",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknatIntygId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getLakarutlatande().setLakarutlatandeId(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No Lakarutlatande Id found!",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateTomtIntygId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getLakarutlatande().setLakarutlatandeId("");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No Lakarutlatande Id found!",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateFelaktigPatientIdKod() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getLakarutlatande().getPatient().getPersonId().setRoot("invalid");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: Wrong o.i.d. for Patient Id! Should be 1.2.752.129.2.1.3.1 or 1.2.752.129.2.1.3.3",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateFelaktigPatientId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getLakarutlatande()
        .getPatient()
        .getPersonId()
        .setExtension("invalid");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: Wrong format for person-id! Valid format is YYYYMMDD-XXXX or YYYYMMDD+XXXX.",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificatePatientIdUtanSekelsiffror() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getLakarutlatande()
        .getPatient()
        .getPersonId()
        .setExtension("121212-1212");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: Wrong format for person-id! Valid format is YYYYMMDD-XXXX or YYYYMMDD+XXXX.",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificatePatientIdUtanBindestreckKorrigeras() throws Exception {
    RevokeMedicalCertificateRequestType request = revokeRequest();
    request.getRevoke().getLakarutlatande().getPatient().getPersonId().setExtension("191212121212");
    when(certificateService.revokeCertificate(PERSONNUMMER, CERTIFICATE_ID))
        .thenReturn(new Certificate(CERTIFICATE_ID));

    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, request);

    assertEquals(ResultCodeEnum.OK, response.getResult().getResultCode());
  }

  @Test
  void testRevokeMedicalCertificateSaknatSigneringsdatum() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getLakarutlatande().setSigneringsTidpunkt(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No signeringstidpunkt found!",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknadVardreferens() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().setVardReferensId(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No vardReferens found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknatAvsantTidpunkt() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().setAvsantTidpunkt(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No avsantTidpunkt found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknatAdressVard() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().setAdressVard(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No vardAdress element found!",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknadHosPersonal() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getAdressVard().setHosPersonal(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No SkapadAvHosPersonal element found!",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateFelaktigPersonalIdKod() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getAdressVard().getHosPersonal().getPersonalId().setRoot("invalid");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: Wrong o.i.d. for personalId! Should be 1.2.752.129.2.1.4.1",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateTomtPersonalId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getAdressVard().getHosPersonal().getPersonalId().setExtension("");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No personal-id found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknadEnhet() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getAdressVard().getHosPersonal().setEnhet(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No enhet element found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknadEnhetId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getAdressVard().getHosPersonal().getEnhet().setEnhetsId(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No enhets-id found!\n"
            + "Wrong o.i.d. for enhetsId! Should be 1.2.752.129.2.1.4.1",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateFelaktigEnhetIdKod() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getAdressVard()
        .getHosPersonal()
        .getEnhet()
        .getEnhetsId()
        .setRoot("invalid");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: Wrong o.i.d. for enhetsId! Should be 1.2.752.129.2.1.4.1",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateTomtEnhetId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getAdressVard()
        .getHosPersonal()
        .getEnhet()
        .getEnhetsId()
        .setExtension("");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No enhets-id found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknatEnhetnamn() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getAdressVard().getHosPersonal().getEnhet().setEnhetsnamn(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No enhetsnamn found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknadVardgivare() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest.getRevoke().getAdressVard().getHosPersonal().getEnhet().setVardgivare(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No vardgivare element found!",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknadVardgivareId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getAdressVard()
        .getHosPersonal()
        .getEnhet()
        .getVardgivare()
        .setVardgivareId(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No vardgivare-id found!\n"
            + "Wrong o.i.d. for vardgivareId! Should be 1.2.752.129.2.1.4.1",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateFelaktigVardgivareIdKod() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getAdressVard()
        .getHosPersonal()
        .getEnhet()
        .getVardgivare()
        .getVardgivareId()
        .setRoot("invalid");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: Wrong o.i.d. for vardgivareId! Should be 1.2.752.129.2.1.4.1",
        response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateTomtVardgivareId() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getAdressVard()
        .getHosPersonal()
        .getEnhet()
        .getVardgivare()
        .getVardgivareId()
        .setExtension("");
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No vardgivare-id found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }

  @Test
  void testRevokeMedicalCertificateSaknatVardgivarenamn() throws Exception {
    RevokeMedicalCertificateRequestType invalidRequest = revokeRequest();
    invalidRequest
        .getRevoke()
        .getAdressVard()
        .getHosPersonal()
        .getEnhet()
        .getVardgivare()
        .setVardgivarnamn(null);
    RevokeMedicalCertificateResponseType response =
        responder.revokeMedicalCertificate(ADDRESS, invalidRequest);

    assertEquals(ResultCodeEnum.ERROR, response.getResult().getResultCode());
    assertEquals(ErrorIdEnum.VALIDATION_ERROR, response.getResult().getErrorId());
    assertEquals(
        "Validation Error(s) found: No vardgivarenamn found!", response.getResult().getErrorText());
    Mockito.verifyNoInteractions(statisticsService);
    Mockito.verifyNoInteractions(sjukfallCertificateService);
    Mockito.verifyNoInteractions(certificateService);
  }
}
