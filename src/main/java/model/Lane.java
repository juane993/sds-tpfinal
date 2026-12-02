package model;

public enum Lane {
    OUTER(0, "outer"),
    INNER(1, "inner");

    private final int index;
    private final String label;

    Lane(int index, String label) {
        this.index = index;
        this.label = label;
    }

    public int index() {
        return index;
    }

    public String label() {
        return label;
    }
}
