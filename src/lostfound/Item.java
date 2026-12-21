package lostfound;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public abstract class Item implements Reportable, java.io.Serializable {
    private final int id;
    private final String name;
    private final String category;
    private final String description;
    private final String location;
    private final User reporter;
    private final LocalDateTime reportedAt;
    private Status status;

    protected Item(int id, String name, String category, String description,
                   String location, User reporter, Status status) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.description = description;
        this.location = location;
        this.reporter = reporter;
        this.status = status;
        this.reportedAt = LocalDateTime.now();
    }

    public abstract String getType();

    /** Each item type decides which status changes are allowed (polymorphism). */
    public abstract boolean canTransitionTo(Status next);

    public int getId() { return id; }
    public String getName() { return name; }
    public String getCategory() { return category; }
    public String getDescription() { return description; }
    public String getLocation() { return location; }
    public User getReporter() { return reporter; }
    public LocalDateTime getReportedAt() { return reportedAt; }
    public synchronized Status getStatus() { return status; }
    public synchronized void setStatus(Status status) { this.status = status; }

    @Override
    public String getReportSummary() {
        return "#" + id + " [" + getStatus() + "] " + name + " (" + category + ") - " + location;
    }

    @Override
    public String getReportDetails() {
        return "ID: " + id + "\n"
             + "Type: " + getType() + "\n"
             + "Name: " + name + "\n"
             + "Category: " + category + "\n"
             + "Description: " + description + "\n"
             + "Location: " + location + "\n"
             + "Status: " + getStatus() + "\n"
             + "Reported by: " + reporter + "\n"
             + "Reported at: " + reportedAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}
