package lostfound;

public class FoundItem extends Item {
    public FoundItem(int id, String name, String category, String description,
                     String location, User reporter) {
        super(id, name, category, description, location, reporter, Status.FOUND);
    }

    @Override
    public String getType() {
        return "Found Item";
    }

    /** A found item can only be returned to its owner. RETURNED is final. */
    @Override
    public boolean canTransitionTo(Status next) {
        return getStatus() == Status.FOUND && next == Status.RETURNED;
    }
}
