package lostfound;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Automated tests of the donation list.
 * Start a fresh Server with a short waiting period first:
 *   java -Ddonation.seconds=2 -cp out lostfound.Server
 * then run:  java -cp out lostfound.DonationTestRunner
 */
public class DonationTestRunner {
    private static final int WAIT_SECONDS = 2;
    private static int passed = 0, failed = 0;

    private static void check(String name, boolean condition) {
        System.out.println((condition ? "PASS  " : "FAIL  ") + name);
        if (condition) passed++; else failed++;
    }

    private static int idOf(ServerConnection.Response r) {
        return Integer.parseInt(r.getMessage().replaceAll("\\D+", ""));
    }

    private static boolean listed(ServerConnection c, int id) throws Exception {
        for (String row : c.request("DONATIONS").getData()) {
            if (row.split("\\|")[1].equals(String.valueOf(id))) return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        List<String> veliNotes = new CopyOnWriteArrayList<>();
        List<String> ayseNotes = new CopyOnWriteArrayList<>();
        List<String> mehmetNotes = new CopyOnWriteArrayList<>();
        ServerConnection veli = new ServerConnection("localhost", Server.PORT, veliNotes::add);
        ServerConnection ayse = new ServerConnection("localhost", Server.PORT, ayseNotes::add);
        ServerConnection mehmet = new ServerConnection("localhost", Server.PORT, mehmetNotes::add);
        veli.request("LOGIN", "veli", "pw");
        ayse.request("LOGIN", "ayse", "pw");
        mehmet.request("LOGIN", "mehmet", "pw");

        int coat = idOf(veli.request("REGISTER_FOUND", "Black Coat", "Clothing", "Winter coat", "Cafeteria"));
        int scarf = idOf(veli.request("REGISTER_FOUND", "Red Scarf", "Clothing", "Wool", "Gym"));
        int keys = idOf(veli.request("REPORT_LOST", "Car Keys", "Keys", "", "Parking"));
        int phone = idOf(veli.request("REGISTER_FOUND", "Old Phone", "Electronics", "", "Library"));
        veli.request("UPDATE_STATUS", String.valueOf(phone), "RETURNED");

        // ---- before the waiting period
        check("D01 new found item is not in the donation list yet", !listed(ayse, coat));
        check("D02 taking it before the period is rejected",
              !ayse.request("TAKE", String.valueOf(coat)).isOk());
        check("D03 owner can still claim during the period",
              mehmet.request("CLAIM", String.valueOf(scarf), "Red wool scarf with my initials").isOk());

        TimeUnit.SECONDS.sleep(WAIT_SECONDS + 1);

        // ---- after the waiting period
        check("D04 unclaimed found item appears in the donation list", listed(mehmet, coat));
        check("D05 lost reports never appear in the donation list", !listed(mehmet, keys));
        check("D06 returned items never appear in the donation list", !listed(mehmet, phone));
        check("D07 claims are closed once the item is in the donation list",
              !mehmet.request("CLAIM", String.valueOf(coat), "This is my black coat").isOk());

        ServerConnection.Response r = ayse.request("TAKE", String.valueOf(coat));
        check("D08 first user takes the item", r.isOk());
        check("D09 second user cannot take the same item",
              !mehmet.request("TAKE", String.valueOf(coat)).isOk());
        check("D10 taken item disappears from the other user's list", !listed(mehmet, coat));
        check("D11 status becomes DONATED",
              String.join("\n", mehmet.request("DETAILS", String.valueOf(coat)).getData()).contains("Status: DONATED"));
        check("D12 DONATED is final for the reporter",
              !veli.request("UPDATE_STATUS", String.valueOf(coat), "RETURNED").isOk());

        TimeUnit.MILLISECONDS.sleep(500);
        check("D13 other users are notified that the item was taken",
              mehmetNotes.stream().anyMatch(n -> n.contains("#" + coat) && n.contains("has been taken")));
        check("D14 only the reporter learns who took it",
              veliNotes.stream().anyMatch(n -> n.contains("taken as a donation by ayse"))
              && mehmetNotes.stream().noneMatch(n -> n.contains("by ayse")));

        // ---- two users press "Take" at the same moment
        AtomicInteger winners = new AtomicInteger();
        Thread[] threads = new Thread[2];
        for (int t = 0; t < 2; t++) {
            final ServerConnection c = (t == 0) ? ayse : mehmet;
            threads[t] = new Thread(() -> {
                try {
                    if (c.request("TAKE", String.valueOf(scarf)).isOk()) winners.incrementAndGet();
                } catch (Exception e) { e.printStackTrace(); }
            });
        }
        for (Thread t : threads) t.start();
        for (Thread t : threads) t.join();
        check("D15 simultaneous take: exactly one user receives the item", winners.get() == 1);

        // ---- automatic announcement (the server checks every 5 seconds)
        int umbrella = idOf(veli.request("REGISTER_FOUND", "Blue Umbrella", "Accessories", "", "Library"));
        TimeUnit.SECONDS.sleep(WAIT_SECONDS + 6);
        check("D16 users are notified when an item enters the donation list",
              mehmetNotes.stream().anyMatch(n -> n.contains("New item in Donation Items: #" + umbrella + " ")));
        TimeUnit.SECONDS.sleep(6);
        check("D17 each item is announced only once",
              mehmetNotes.stream().filter(n -> n.contains("New item in Donation Items: #" + umbrella + " ")).count() == 1);

        veli.close();
        ayse.close();
        mehmet.close();
        System.out.println("\nResult: " + passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
