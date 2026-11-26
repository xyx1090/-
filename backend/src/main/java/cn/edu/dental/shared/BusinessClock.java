package cn.edu.dental.shared;

import java.time.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class BusinessClock {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final Clock clock;
    @Autowired public BusinessClock() { this(Clock.systemUTC()); }
    public BusinessClock(Clock clock) { this.clock = clock; }
    public Instant now() { return clock.instant(); }
    public OffsetDateTime timestamp() { return now().atOffset(ZoneOffset.UTC); }
    public OffsetDateTime actual(OffsetDateTime value) {
        if (value == null || value.toInstant().isAfter(now())) throw ApiException.invalid("实际发生时间不得晚于当前时间");
        return value;
    }
}
