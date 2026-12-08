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
package se.inera.intyg.intygstjanst.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.xml.ws.Endpoint;
import java.util.List;
import org.apache.cxf.Bus;
import org.apache.cxf.bus.spring.SpringBus;
import org.apache.cxf.jaxws.EndpointImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner;
import org.springframework.context.annotation.Configuration;
import se.inera.ifv.insuranceprocess.healthreporting.revokemedicalcertificate.rivtabp20.v1.RevokeMedicalCertificateResponderInterface;
import se.inera.intyg.intygstjanst.application.certificate.RevokeMedicalCertificateResponderImpl;
import se.inera.intyg.intygstjanst.application.certificate.service.CertificateSenderService;
import se.inera.intyg.intygstjanst.application.certificate.service.CertificateService;
import se.inera.intyg.intygstjanst.application.certificate.service.RevocationForwardingPolicy;
import se.inera.intyg.intygstjanst.application.certificate.service.StatisticsService;
import se.inera.intyg.intygstjanst.application.sickleave.services.SjukfallCertificateService;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties;
import se.inera.intyg.intygstjanst.infrastructure.logging.HashUtility;
import se.inera.intyg.intygstjanst.infrastructure.logging.MonitoringLogService;

/**
 * Two beans implement {@link RevokeMedicalCertificateResponderInterface}: the local responder and
 * the NTJP client. This test lets Spring resolve both injection points from the real {@link
 * CxfEndpointConfig} and {@link CxfClientConfig}, with the responder found by component scan as the
 * application finds it. Every bean is lazy, so only what a test asks for is created.
 */
class RevokeMedicalCertificateEndpointWiringTest {

  private static final String NTJP_ADDRESS = "http://localhost/ntjp/revoke-medical-certificate";

  private AnnotationConfigApplicationContext context;

  @BeforeEach
  void setUp() {
    context = new AnnotationConfigApplicationContext();
    context.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor());
    registerMocks();
    context.register(
        CxfBus.class,
        CxfClientConfig.class,
        CxfEndpointConfig.class,
        RevokeMedicalCertificateByTypeConsumer.class);
    final var scanner = new ClassPathBeanDefinitionScanner(context);
    scanner.addExcludeFilter(
        (metadataReader, metadataReaderFactory) ->
            !metadataReader
                .getClassMetadata()
                .getClassName()
                .equals(RevokeMedicalCertificateResponderImpl.class.getName()));
    scanner.scan(RevokeMedicalCertificateResponderImpl.class.getPackageName());
    context.refresh();
  }

  /**
   * Registered as ready singletons, so Spring does not autowire the mocks' inherited fields, and
   * the responder's own fields are satisfied.
   */
  private void registerMocks() {
    final var appProperties = mock(AppProperties.class, RETURNS_DEEP_STUBS);
    when(appProperties.ntjp().endpoints().revokeMedicalCertificateV1()).thenReturn(NTJP_ADDRESS);
    final var beanFactory = context.getBeanFactory();
    beanFactory.registerSingleton("appProperties", appProperties);
    List.of(
            CertificateService.class,
            CertificateSenderService.class,
            MonitoringLogService.class,
            StatisticsService.class,
            SjukfallCertificateService.class,
            RevocationForwardingPolicy.class,
            HashUtility.class)
        .forEach(type -> beanFactory.registerSingleton(type.getSimpleName(), mock(type)));
  }

  @AfterEach
  void tearDown() {
    context.close();
  }

  @Test
  void shouldPublishLocalResponderOnRevokeMedicalCertificateEndpoint() {
    final var endpoint =
        (EndpointImpl) context.getBean("revokeMedicalCertificateEndpoint", Endpoint.class);

    assertInstanceOf(RevokeMedicalCertificateResponderImpl.class, endpoint.getImplementor());
  }

  @Test
  void shouldInjectNtjpClientWhereInterfaceIsAutowiredByType() {
    final var consumer = context.getBean(RevokeMedicalCertificateByTypeConsumer.class);

    assertSame(
        context.getBean("revokeMedicalCertificateClient"), consumer.revokeMedicalCertificate);
  }

  /** Injects the interface by type only, as common's fk7263 module API does. */
  static class RevokeMedicalCertificateByTypeConsumer {

    private final RevokeMedicalCertificateResponderInterface revokeMedicalCertificate;

    RevokeMedicalCertificateByTypeConsumer(
        RevokeMedicalCertificateResponderInterface revokeMedicalCertificate) {
      this.revokeMedicalCertificate = revokeMedicalCertificate;
    }
  }

  @Configuration
  static class CxfBus {

    @Bean(Bus.DEFAULT_BUS_ID)
    SpringBus cxf() {
      return new SpringBus();
    }
  }
}
