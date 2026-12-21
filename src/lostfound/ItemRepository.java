package lostfound;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Storage shared by all client handler threads.
 * Data is persisted to a file after every change and loaded again at start-up.
 */
public class ItemRepository {
    /**
     * Waiting period before an unclaimed found item goes to the donation list.
     * Real rule: 5 years after it was registered (Turkish Civil Code, Art. 771) - see donationDate().
     * Demo: 180 seconds (3 minutes) by default, so that the feature can be shown live.
     * It can still be changed when starting the server, e.g. -Ddonation.seconds=2 for the tests.
     */
    private static final Long DONATION_SECONDS = Long.getLong("donation.seconds", 180L);

    private final Map<Integer, Item> items = new HashMap<>();
    private final List<Claim> claims = new ArrayList<>();
    private final List<Donation> donations = new ArrayList<>();
    /** username -> SHA-256 hash of the password (the password itself is never stored). */
    private final Map<String, String> passwordHashes = new HashMap<>();
    /** IDs of donation items already announced to the users (kept in memory only, not saved). */
    private final Set<Integer> announcedDonations = new HashSet<>();
    private int nextId = 1;
    private final Path file;

    public ItemRepository(String filePath) {
        this.file = Paths.get(filePath);
        load();
    }

    // ---------- operations ----------

    public synchronized Item addLostItem(String name, String category, String description,
                                         String location, User reporter) throws LostFoundException {
        validate(name, category, location);
        Item item = new LostItem(nextId++, name, category, description, location, reporter);
        items.put(item.getId(), item);
        save();
        return item;
    }

    public synchronized Item addFoundItem(String name, String category, String description,
                                          String location, User reporter) throws LostFoundException {
        validate(name, category, location);
        Item item = new FoundItem(nextId++, name, category, description, location, reporter);
        items.put(item.getId(), item);
        save();
        return item;
    }

    public synchronized Item getItem(int id) throws LostFoundException {
        Item item = items.get(id);
        if (item == null) {
            throw new LostFoundException("Item not found");
        }
        return item;
    }

    /** Empty name/category means "any". Name matching is partial, category matching is exact; both ignore case. */
    public synchronized List<Item> search(String name, String category) {
        List<Item> result = new ArrayList<>();
        for (Item item : items.values()) {
            boolean nameOk = name.isEmpty() || item.getName().toLowerCase().contains(name.toLowerCase());
            boolean catOk = category.isEmpty() || item.getCategory().equalsIgnoreCase(category);
            if (nameOk && catOk) {
                result.add(item);
            }
        }
        result.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        return result;
    }

    public synchronized Item updateStatus(int id, Status status, User user) throws LostFoundException {
        Item item = getItem(id);
        if (!item.getReporter().getUsername().equals(user.getUsername())) {
            throw new LostFoundException("Only the reporter can update the status");
        }
        if (!item.canTransitionTo(status)) {
            throw new LostFoundException("Status cannot change from " + item.getStatus() + " to " + status);
        }
        item.setStatus(status);
        save();
        return item;
    }

    public synchronized Item addClaim(int id, User user, String message) throws LostFoundException {
        Item item = getItem(id);
        if (item.getStatus() != Status.FOUND) {
            throw new LostFoundException("Only items with status FOUND can be claimed");
        }
        if (item.getReporter().getUsername().equals(user.getUsername())) {
            throw new LostFoundException("You cannot claim your own report");
        }
        if (message.isEmpty()) {
            throw new LostFoundException("Claim message is required");
        }
        if (isInDonationList(item)) {
            throw new LostFoundException("The claim period for this item has ended; it is now in the donation list");
        }
        claims.add(new Claim(id, user, message));
        save();
        return item;
    }

    // ---------- donation of unclaimed found items ----------

    /** Date and time from which a found item may be given to a person in need. */
    public static LocalDateTime donationDate(Item item) {
        // Real deployment (5 years): uncomment the next line and delete the demo line below.
        // return item.getReportedAt().plusYears(5);
        return item.getReportedAt().plusSeconds(DONATION_SECONDS);   // demo: 180 seconds
    }

    /** Only found items that are still waiting for their owner after the waiting period are listed. */
    private boolean isInDonationList(Item item) {
        return item instanceof FoundItem
            && item.getStatus() == Status.FOUND
            && !LocalDateTime.now().isBefore(donationDate(item));
    }

    public synchronized List<Item> getDonationItems() {
        List<Item> result = new ArrayList<>();
        for (Item item : items.values()) {
            if (isInDonationList(item)) {
                result.add(item);
            }
        }
        result.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        return result;
    }

    /** Items that entered the donation list since the last call; each item is returned only once. */
    public synchronized List<Item> takeNewDonationItems() {
        List<Item> result = new ArrayList<>();
        for (Item item : getDonationItems()) {
            if (announcedDonations.add(item.getId())) {
                result.add(item);
            }
        }
        return result;
    }

    /** First come, first served: the first user who takes the item receives it. */
    public synchronized Item takeDonation(int id, User user) throws LostFoundException {
        Item item = getItem(id);
        if (!(item instanceof FoundItem)) {
            throw new LostFoundException("Only found items can be donated");
        }
        if (item.getStatus() != Status.FOUND) {
            throw new LostFoundException("This item is no longer available");
        }
        if (!isInDonationList(item)) {
            throw new LostFoundException("This item is not in the donation list yet");
        }
        item.setStatus(Status.DONATED);
        donations.add(new Donation(id, user));
        save();
        return item;
    }

    /** Claims submitted for one item, in the order they arrived. */
    public synchronized List<Claim> getClaims(int itemId) {
        List<Claim> result = new ArrayList<>();
        for (Claim c : claims) {
            if (c.getItemId() == itemId) {
                result.add(c);
            }
        }
        return result;
    }

    /** The user's FOUND items that have ownership claims waiting for a decision (reminder at login). */
    public synchronized List<Item> getItemsWithPendingClaims(String username) {
        List<Item> result = new ArrayList<>();
        for (Item item : items.values()) {
            if (item.getReporter().getUsername().equals(username)
                    && item.getStatus() == Status.FOUND
                    && !getClaims(item.getId()).isEmpty()) {
                result.add(item);
            }
        }
        result.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        return result;
    }

    private void validate(String name, String category, String location) throws LostFoundException {
        if (name.isEmpty() || category.isEmpty() || location.isEmpty()) {
            throw new LostFoundException("Name, category and location are required");
        }
    }

    // ---------- passwords ----------

    /**
     * The first login with a new username sets its password;
     * every later login with that username must use the same password.
     */
    public synchronized void checkPassword(String username, String password) throws LostFoundException {
        if (password == null || password.isEmpty()) {
            throw new LostFoundException("Password required");
        }
        String hash = sha256(username + ":" + password);
        String saved = passwordHashes.get(username);
        if (saved == null) {
            passwordHashes.put(username, hash);
            save();
        } else if (!saved.equals(hash)) {
            throw new LostFoundException("Wrong password");
        }
    }

    private static String sha256(String text) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    // ---------- persistence ----------

    private void save() throws LostFoundException {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = Paths.get(file.toString() + ".tmp");
            try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(tmp))) {
                out.writeInt(nextId);
                out.writeObject(new ArrayList<>(items.values()));
                out.writeObject(new ArrayList<>(claims));
                out.writeObject(new ArrayList<>(donations));
                out.writeObject(new HashMap<>(passwordHashes));
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new LostFoundException("Could not save data: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (ObjectInputStream in = new ObjectInputStream(Files.newInputStream(file))) {
            nextId = in.readInt();
            for (Item item : (List<Item>) in.readObject()) {
                items.put(item.getId(), item);
            }
            claims.addAll((List<Claim>) in.readObject());
            try {
                donations.addAll((List<Donation>) in.readObject());
                passwordHashes.putAll((Map<String, String>) in.readObject());
            } catch (java.io.EOFException e) {
                // data file written by a previous version: no donation list and/or no passwords yet
            }
            System.out.println("[Repository] Loaded " + items.size() + " item(s) from " + file);
        } catch (IOException | ClassNotFoundException e) {
            System.out.println("[Repository] Could not read data file, starting empty: " + e.getMessage());
        }
    }
}
