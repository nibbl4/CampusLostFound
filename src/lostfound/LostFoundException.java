package lostfound;

/** Checked exception for all business-rule and validation errors. */
public class LostFoundException extends Exception {
    public LostFoundException(String message) {
        super(message);
    }
}
