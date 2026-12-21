package lostfound;

public class Claim implements java.io.Serializable {
    private final int itemId;
    private final User claimant;
    private final String message;

    public Claim(int itemId, User claimant, String message) {
        this.itemId = itemId;
        this.claimant = claimant;
        this.message = message;
    }

    public int getItemId() { return itemId; }
    public User getClaimant() { return claimant; }
    public String getMessage() { return message; }
}
