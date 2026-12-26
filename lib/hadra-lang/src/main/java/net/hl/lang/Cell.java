package net.hl.lang;

/** the cell a local variable lives in when a lambda or an anonymous class captures it and something assigns it (Java only captures what is final) */
public final class Cell<T> {
    public T value;

    public Cell(T value) {
        this.value = value;
    }

    @Override
    public String toString() {
        return String.valueOf(value);
    }
}
