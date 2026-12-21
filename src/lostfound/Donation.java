package lostfound;

import java.time.LocalDateTime;

/** Records who took an unclaimed found item from the donation list, and when. */
public class Donation implements java.io.Serializable {
    private final int itemId;
    private final User taker;
    private final LocalDateTime takenAt;

    public Donation(int itemId, User taker) {
        this.itemId = itemId;
        this.taker = taker;
        this.takenAt = LocalDateTime.now();
    }

    public int getItemId() { return itemId; }
    public User getTaker() { return taker; }
    public LocalDateTime getTakenAt() { return takenAt; }
}
