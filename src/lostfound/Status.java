package lostfound;

public enum Status {
    LOST, FOUND, RETURNED,
    /** A found item whose owner did not appear within the legal period and that was taken by a person in need. Final. */
    DONATED
}
