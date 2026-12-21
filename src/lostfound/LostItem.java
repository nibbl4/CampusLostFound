package lostfound;

public class LostItem extends Item {
    public LostItem(int id, String name, String category, String description,
                    String location, User reporter) {
        super(id, name, category, description, location, reporter, Status.LOST);
    }

    @Override
    public String getType() {
        return "Lost Item";
    }

    /** A lost item can be found, or returned to its owner. RETURNED is final. */
    @Override
    public boolean canTransitionTo(Status next) {
        Status now = getStatus();
        if (now == Status.LOST) return next == Status.FOUND || next == Status.RETURNED;
        if (now == Status.FOUND) return next == Status.RETURNED;
        return false;
    }
}
