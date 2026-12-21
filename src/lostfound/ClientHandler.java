package lostfound;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.List;
import java.util.Locale;

/** One thread per connected client. Protocol: one request line "COMMAND|arg|arg", reply ends with "END". */
public class ClientHandler implements Runnable {
    private final Socket socket;
    private final Server server;
    private final ItemRepository repo;
    private PrintWriter out;
    private User user;

    public ClientHandler(Socket socket, Server server, ItemRepository repo) {
        this.socket = socket;
        this.server = server;
        this.repo = repo;
    }

    public User getUser() { return user; }

    public synchronized void send(String line) {
        out.println(line);
    }

    private synchronized void reply(String... lines) {
        for (String l : lines) {
            for (String part : l.split("\n")) {
                out.println(part);
            }
        }
        out.println("END");
    }

    @Override
    public void run() {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {
            out = new PrintWriter(socket.getOutputStream(), true);
            String line;
            while ((line = in.readLine()) != null) {
                handle(line.split("\\|", -1));
            }
        } catch (IOException e) {
            // client disconnected
        } finally {
            server.remove(this);
            try { socket.close(); } catch (IOException ignored) { }
            System.out.println("[Server] Client disconnected: " + (user == null ? "?" : user));
        }
    }

    private void handle(String[] p) {
        String cmd = p[0];
        if (cmd.equals("LOGIN")) {
            if (p.length < 2 || p[1].trim().isEmpty()) { reply("ERR|Username required"); return; }
            try {
                repo.checkPassword(p[1].trim(), arg(p, 2));
            } catch (LostFoundException e) {
                reply("ERR|" + e.getMessage());
                return;
            }
            user = new User(p[1].trim());
            System.out.println("[Server] Client logged in: " + user);
            reply("OK|Welcome " + user);
            // Reminder: claims that arrived on the user's found items (also while the user was offline).
            for (Item item : repo.getItemsWithPendingClaims(user.getUsername())) {
                server.getProcessor().submit(new Event("Item #" + item.getId() + " (" + item.getName() + ") has "
                    + repo.getClaims(item.getId()).size() + " ownership claim(s) waiting for your decision",
                    user.getUsername()));
            }
            return;
        }
        if (user == null) { reply("ERR|Login first"); return; }

        try {
            switch (cmd) {
                case "REPORT_LOST":
                case "REGISTER_FOUND": {
                    String name = arg(p, 1), category = arg(p, 2), desc = arg(p, 3), loc = arg(p, 4);
                    Item item = cmd.equals("REPORT_LOST")
                        ? repo.addLostItem(name, category, desc, loc, user)
                        : repo.addFoundItem(name, category, desc, loc, user);
                    server.getProcessor().submit(new Event(
                        "New " + item.getType().toLowerCase(Locale.ROOT) + " report by " + user + ": " + item.getReportSummary(), null));
                    reply("OK|Report saved with ID " + item.getId());
                    break;
                }
                case "SEARCH": {
                    List<Item> found = repo.search(arg(p, 1), arg(p, 2));
                    StringBuilder sb = new StringBuilder("OK|" + found.size() + " item(s) found");
                    for (Item i : found) {
                        sb.append("\nROW|").append(i.getId()).append("|").append(i.getType()).append("|")
                          .append(i.getName()).append("|").append(i.getCategory()).append("|")
                          .append(i.getLocation()).append("|").append(i.getStatus());
                    }
                    reply(sb.toString());
                    break;
                }
                case "DETAILS": {
                    Item item = repo.getItem(Integer.parseInt(arg(p, 1)));
                    StringBuilder sb = new StringBuilder(item.getReportDetails());
                    // only the reporter of the item can read the ownership claims
                    if (item.getReporter().getUsername().equals(user.getUsername())) {
                        List<Claim> itemClaims = repo.getClaims(item.getId());
                        sb.append("\nClaims: ").append(itemClaims.size());
                        for (Claim c : itemClaims) {
                            sb.append("\n  Claim by ").append(c.getClaimant()).append(": ").append(c.getMessage());
                        }
                    }
                    reply("OK|Item details", sb.toString());
                    break;
                }
                case "UPDATE_STATUS": {
                    Status s = Status.valueOf(arg(p, 2).toUpperCase());
                    Item item = repo.updateStatus(Integer.parseInt(arg(p, 1)), s, user);
                    server.getProcessor().submit(new Event(
                        "Status updated by " + user + ": " + item.getReportSummary(), null));
                    reply("OK|Status updated to " + s);
                    break;
                }
                case "CLAIM": {
                    String msg = arg(p, 2);
                    Item item = repo.addClaim(Integer.parseInt(arg(p, 1)), user, msg);
                    server.getProcessor().submit(new Event(
                        "Ownership claim on item #" + item.getId() + " (" + item.getName() + ") by "
                            + user + ": " + msg, item.getReporter().getUsername()));
                    reply("OK|Claim submitted");
                    break;
                }
                case "DONATIONS": {
                    List<Item> list = repo.getDonationItems();
                    StringBuilder sb = new StringBuilder("OK|" + list.size() + " item(s) available for donation");
                    for (Item i : list) {
                        sb.append("\nROW|").append(i.getId()).append("|").append(i.getType()).append("|")
                          .append(i.getName()).append("|").append(i.getCategory()).append("|")
                          .append(i.getLocation()).append("|").append(i.getStatus());
                    }
                    reply(sb.toString());
                    break;
                }
                case "TAKE": {
                    Item item = repo.takeDonation(Integer.parseInt(arg(p, 1)), user);
                    // to everybody: the item disappears from every open donation list
                    server.getProcessor().submit(new Event(
                        "Donation item #" + item.getId() + " (" + item.getName() + ") has been taken", null));
                    // to the person who registered the item
                    server.getProcessor().submit(new Event(
                        "The item you registered, #" + item.getId() + " (" + item.getName()
                            + "), was taken as a donation by " + user, item.getReporter().getUsername()));
                    reply("OK|You received item #" + item.getId() + " as a donation");
                    break;
                }
                default:
                    reply("ERR|Unknown command");
            }
        } catch (LostFoundException e) {
            reply("ERR|" + e.getMessage());
        } catch (NumberFormatException e) {
            reply("ERR|Invalid item ID");
        } catch (IllegalArgumentException e) {
            reply("ERR|Invalid status (use LOST, FOUND or RETURNED)");
        }
    }

    private static String arg(String[] p, int i) {
        return i < p.length ? p[i].trim() : "";
    }
}
