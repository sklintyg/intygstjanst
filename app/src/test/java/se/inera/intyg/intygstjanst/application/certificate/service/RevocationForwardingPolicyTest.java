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
package se.inera.intyg.intygstjanst.application.certificate.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties.Revocation;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties.Revocation.NotForwarded;

class RevocationForwardingPolicyTest {

  private static final String TYPE = "fk7263";

  @Test
  void shouldNotSuppressTypeThatIsNotListed() {
    final var policy = policyWith(new NotForwarded(TYPE, null));

    assertFalse(policy.isForwardingSuppressed("lisjp", "1.0"));
  }

  @Test
  void shouldSuppressEveryVersionWhenEntryHasNoVersions() {
    final var policy = policyWith(new NotForwarded(TYPE, null));

    assertTrue(policy.isForwardingSuppressed(TYPE, "1.0"));
    assertTrue(policy.isForwardingSuppressed(TYPE, null));
  }

  @Test
  void shouldSuppressEveryVersionWhenVersionsIsEmpty() {
    final var policy = policyWith(new NotForwarded(TYPE, List.of()));

    assertTrue(policy.isForwardingSuppressed(TYPE, "1.0"));
  }

  @Test
  void shouldSuppressListedVersion() {
    final var policy = policyWith(new NotForwarded(TYPE, List.of("1.0")));

    assertTrue(policy.isForwardingSuppressed(TYPE, "1.0"));
  }

  @Test
  void shouldNotSuppressVersionThatIsNotListed() {
    final var policy = policyWith(new NotForwarded(TYPE, List.of("1.0")));

    assertFalse(policy.isForwardingSuppressed(TYPE, "2.0"));
  }

  @Test
  void shouldNotSuppressUnknownVersionWhenEntryHasVersions() {
    final var policy = policyWith(new NotForwarded(TYPE, List.of("1.0")));

    assertFalse(policy.isForwardingSuppressed(TYPE, null));
  }

  @Test
  void shouldNotSuppressWhenRevocationIsNotConfigured() {
    final var policy = new RevocationForwardingPolicy(appProperties(null));

    assertFalse(policy.isForwardingSuppressed(TYPE, "1.0"));
  }

  private static RevocationForwardingPolicy policyWith(NotForwarded... entries) {
    return new RevocationForwardingPolicy(appProperties(new Revocation(List.of(entries))));
  }

  private static AppProperties appProperties(Revocation revocation) {
    return new AppProperties(null, null, null, null, null, null, null, null, revocation);
  }
}
