package cn.edu.dental.scheduling;

import java.util.UUID;

/** US2 supplies appointment occupancy without allowing catalog code to alter booking history. */
public interface SlotOccupancyPort {
    boolean hasHistory(UUID slot);
    boolean occupied(UUID slot);
    String occupiedSql(String slotAlias);
}
