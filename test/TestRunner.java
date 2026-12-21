package lostfound;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/** Automated tests. Start a fresh Server first (delete data/ folder), then run this class. */
public class TestRunner {
    private static int passed = 0, failed = 0;

    private static void check(String name, boolean condition) {
        System.out.println((condition ? "PASS  " : "FAIL  ") + name);
        if (condition) passed++; else failed++;
    }

    public static void main(String[] args) throws Exception {
        List<String> aliNotes = new CopyOnWriteArrayList<>();
        List<String> veliNotes = new CopyOnWriteArrayList<>();
        ServerConnection veli = new ServerConnection("localhost", Server.PORT, veliNotes::add);
        ServerConnection ali = new ServerConnection("localhost", Server.PORT, aliNotes::add);

        check("T01 request before login is rejected", !veli.request("SEARCH", "", "").isOk());
        check("T02 login with empty username is rejected", !veli.request("LOGIN", "").isOk());
        check("T03 login veli", veli.request("LOGIN", "veli", "pw").isOk());
        check("T04 login ali (second client)", ali.request("LOGIN", "ali", "pw").isOk());

        // passwords: the first login of "veli" (T03) set his password to "pw"
        ServerConnection other = new ServerConnection("localhost", Server.PORT, s -> { });
        check("T31 login without password is rejected", !other.request("LOGIN", "veli").isOk());
        check("T32 login with wrong password is rejected", !other.request("LOGIN", "veli", "wrong").isOk());
        check("T33 login with correct password from another client is accepted",
              other.request("LOGIN", "veli", "pw").isOk());
        other.close();

        ServerConnection.Response r = veli.request("REPORT_LOST", "Blue Wallet", "Wallet", "Leather", "Library");
        check("T05 report lost item", r.isOk() && r.getMessage().contains("ID 1"));
        r = veli.request("REGISTER_FOUND", "Black Umbrella", "Umbrella", "Small", "Cafeteria");
        check("T06 register found item", r.isOk() && r.getMessage().contains("ID 2"));
        check("T07 missing required field is rejected", !veli.request("REPORT_LOST", "", "Keys", "x", "Gym").isOk());

        r = ali.request("SEARCH", "wallet", "");
        check("T08 search by name (partial, any case)", r.isOk() && r.getData().size() == 1);
        r = ali.request("SEARCH", "", "umbrella");
        check("T09 search by category", r.isOk() && r.getData().size() == 1);
        r = ali.request("SEARCH", "wallet", "Umbrella");
        check("T10 search with name and category that do not match", r.isOk() && r.getData().isEmpty());
        r = ali.request("SEARCH", "", "");
        check("T11 second client sees reports of first client", r.getData().size() == 2);

        r = ali.request("DETAILS", "1");
        check("T12 item details contain location and status",
              r.isOk() && String.join("\n", r.getData()).contains("Location: Library")
                       && String.join("\n", r.getData()).contains("Status: LOST"));
        check("T13 details of unknown item", !ali.request("DETAILS", "99").isOk());
        check("T14 details with invalid id", !ali.request("DETAILS", "abc").isOk());

        check("T15 non-reporter cannot update status", !ali.request("UPDATE_STATUS", "2", "RETURNED").isOk());
        check("T16 invalid status value is rejected", !veli.request("UPDATE_STATUS", "2", "BROKEN").isOk());

        check("T17 claim on LOST item is rejected", !ali.request("CLAIM", "1", "mine").isOk());
        check("T18 reporter cannot claim own item", !veli.request("CLAIM", "2", "mine").isOk());
        check("T19 claim without message is rejected", !ali.request("CLAIM", "2", "").isOk());
        check("T20 claim on FOUND item", ali.request("CLAIM", "2", "It has a scratch on the handle").isOk());

        // reminder at login: veli logs in again (e.g. after being offline) and is told about the claim
        List<String> veliAgainNotes = new CopyOnWriteArrayList<>();
        List<String> aliAgainNotes = new CopyOnWriteArrayList<>();
        ServerConnection veliAgain = new ServerConnection("localhost", Server.PORT, veliAgainNotes::add);
        ServerConnection aliAgain = new ServerConnection("localhost", Server.PORT, aliAgainNotes::add);
        veliAgain.request("LOGIN", "veli", "pw");
        aliAgain.request("LOGIN", "ali", "pw");
        TimeUnit.MILLISECONDS.sleep(500);
        check("T34 reporter is reminded of waiting claims at login",
              veliAgainNotes.stream().anyMatch(n -> n.contains("Item #2 (Black Umbrella) has 1 ownership claim(s)")));
        check("T35 other users do not get the reminder",
              aliAgainNotes.stream().noneMatch(n -> n.contains("waiting for your decision")));
        veliAgain.close();
        aliAgain.close();

        check("T21 reporter updates status to RETURNED", veli.request("UPDATE_STATUS", "2", "returned").isOk());
        r = ali.request("DETAILS", "2");
        check("T22 new status visible to other client", String.join("\n", r.getData()).contains("Status: RETURNED"));

        TimeUnit.MILLISECONDS.sleep(500);
        check("T23 background notification: new report reached other client",
              aliNotes.stream().anyMatch(n -> n.contains("New lost item report by veli")));
        check("T24 claim notification reached only the reporter",
              veliNotes.stream().anyMatch(n -> n.contains("Ownership claim"))
              && aliNotes.stream().noneMatch(n -> n.contains("Ownership claim")));

        check("T27 RETURNED item cannot go back to LOST", !veli.request("UPDATE_STATUS", "2", "LOST").isOk());
        check("T28 LOST item can become FOUND", veli.request("UPDATE_STATUS", "1", "FOUND").isOk());
        List<String> veliLaterNotes = new CopyOnWriteArrayList<>();
        ServerConnection veliLater = new ServerConnection("localhost", Server.PORT, veliLaterNotes::add);
        veliLater.request("LOGIN", "veli", "pw");
        TimeUnit.MILLISECONDS.sleep(500);
        check("T36 no reminder once the item is RETURNED",
              veliLaterNotes.stream().noneMatch(n -> n.contains("waiting for your decision")));
        veliLater.close();

        check("T29 reporter sees claims in item details",
              String.join("\n", veli.request("DETAILS", "2").getData()).contains("Claim by ali"));
        check("T30 other users do not see the claims",
              !String.join("\n", ali.request("DETAILS", "2").getData()).contains("Claim by"));

        // concurrency: 5 clients each add 20 items at the same time
        Thread[] threads = new Thread[5];
        for (int t = 0; t < 5; t++) {
            final int n = t;
            threads[t] = new Thread(() -> {
                try {
                    ServerConnection c = new ServerConnection("localhost", Server.PORT, s -> { });
                    c.request("LOGIN", "user" + n, "pw");
                    for (int i = 0; i < 20; i++) c.request("REPORT_LOST", "Item" + n + "_" + i, "Other", "d", "Campus");
                    c.close();
                } catch (Exception e) { e.printStackTrace(); }
            });
            threads[t].start();
        }
        for (Thread t : threads) t.join();
        r = ali.request("SEARCH", "", "Other");
        check("T25 100 items from 5 concurrent clients, none lost", r.getData().size() == 100);
        long distinct = r.getData().stream().map(l -> l.split("\\|")[1]).distinct().count();
        check("T26 all item IDs are unique", distinct == 100);

        veli.close();
        ali.close();
        System.out.println("\nResult: " + passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
