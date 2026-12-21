package lostfound;

/** A notification waiting in the background queue. target == null means all clients. */
public class Event {
    private final String message;
    private final String target;

    public Event(String message, String target) {
        this.message = message;
        this.target = target;
    }

    public String getMessage() { return message; }
    public String getTarget() { return target; }
}
