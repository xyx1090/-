package cn.edu.dental.shared;

import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BusinessRulesTest {
    @Test void moneyIsExactAndBounded() {
        assertEquals("0.30", Money.amount("0.10").add(Money.amount("0.20")).toPlainString());
        assertEquals("9999999999.99", Money.amount("9999999999.99").toPlainString());
        for (String input : new String[]{"-0.01", "1.001", "10000000000.00", "NaN", "1e2", " 1.00"}) {
            assertThrows(ApiException.class, () -> Money.amount(input));
        }
        assertThrows(ApiException.class, () -> Money.positive("0.00"));
    }
    @Test void quarterBoundaryUsesBeijingAndRejectsFutureFacts() {
        var c = new BusinessClock(Clock.fixed(Instant.parse("2026-03-31T16:00:00Z"), ZoneOffset.UTC));
        assertEquals(LocalDate.of(2026, 4, 1), c.now().atZone(BusinessClock.ZONE).toLocalDate());
        assertDoesNotThrow(() -> c.actual(OffsetDateTime.parse("2026-04-01T00:00:00+08:00")));
        assertThrows(ApiException.class, () -> c.actual(OffsetDateTime.parse("2026-04-01T00:00:01+08:00")));
    }
    @Test void identifiersAndVersionsCannotSilentlyCoerce() {
        assertThrows(ApiException.class, () -> ApiValidation.uuid("1-1-1-1-1"));
        assertThrows(ApiException.class, () -> ApiValidation.version(1, 2));
        assertThrows(ApiException.class, () -> ApiValidation.text("  ", 1, 50));
        assertEquals("姓名", ApiValidation.text(" 姓名 ", 1, 50));
    }
}
