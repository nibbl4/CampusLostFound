CAMPUS LOST AND FOUND SYSTEM  (BIL343)
Requirements: JDK 17+ and the JavaFX SDK (OpenJFX). Set PATH_TO_FX to the "lib" folder of the JavaFX SDK.

1) Compile (from this folder):
   javac --module-path PATH_TO_FX --add-modules javafx.controls -d out src/lostfound/*.java test/*.java

2) Start the server (first, keep it running; data is saved to data/lostfound.dat):
   java -cp out lostfound.Server

3) Start one or more clients (JavaFX GUI), each in its own terminal:
   java --module-path PATH_TO_FX --add-modules javafx.controls -cp out lostfound.ClientApp
   (enter the server address, e.g. localhost, a username and a password)
   The first login with a new username sets its password; later logins must use the same password.
   Only a SHA-256 hash of the password is stored. There is no password reset in this prototype.

4) Automated tests (start a fresh server first; delete the data folder before):
   java -cp out lostfound.TestRunner

5) Donation list
   A found item whose owner does not come forward within 5 years (Turkish Civil Code, Art. 771)
   appears on the "Donation Items" screen. Anyone in need can take it (first come, first served);
   its status becomes DONATED, which is final. Ownership claims are closed once an item is in the list.
   Lost reports and returned items never appear in the list.

   For a live demo the 5-year period can be shortened when starting the server, e.g. to 1 minute:
      java -Ddonation.seconds=60 -cp out lostfound.Server
   (IntelliJ: Run > Edit Configurations > Server > VM options: -Ddonation.seconds=60)
   Without this option the period is 5 years.

   Donation tests (start a fresh server with a 2-second period first):
      java -Ddonation.seconds=2 -cp out lostfound.Server
      java -cp out lostfound.DonationTestRunner

Notes:
- Status rules: a lost item can go LOST -> FOUND -> RETURNED (or LOST -> RETURNED);
  a found item can only go FOUND -> RETURNED, or FOUND -> DONATED through the donation list.
  RETURNED and DONATED are final.
- The reporter of an item sees the ownership claims for that item on the Item Details screen.
- When an item is taken from the donation list, all users are notified that it is no longer
  available; only the person who registered the item is told who took it.
- Data files written by the previous version can still be read by this version.
