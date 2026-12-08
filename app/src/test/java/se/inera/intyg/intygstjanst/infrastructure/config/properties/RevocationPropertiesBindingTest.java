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
package se.inera.intyg.intygstjanst.infrastructure.config.properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties.Revocation.NotForwarded;

class RevocationPropertiesBindingTest {

  @Test
  void shouldBindNotForwardedEntriesWithAndWithoutVersions() {
    final var binder =
        new Binder(
            new MapConfigurationPropertySource(
                Map.of(
                    "app.revocation.not-forwarded[0].type", "fk7263",
                    "app.revocation.not-forwarded[1].type", "db",
                    "app.revocation.not-forwarded[1].versions[0]", "1.0",
                    "app.revocation.not-forwarded[1].versions[1]", "2.0")));

    final var appProperties = binder.bindOrCreate("app", AppProperties.class);

    assertEquals(
        List.of(new NotForwarded("fk7263", null), new NotForwarded("db", List.of("1.0", "2.0"))),
        appProperties.revocation().notForwarded());
  }
}
