package dev.unwritten;

/** Timing and eligibility of optional story-shrine encounters. */
final class ShrineTrialPolicy {
    enum Kind { HELP, SACRIFICE }
    static final int RADIUS = 14;
    static Kind kind(String dimension) {
        return switch (dimension) {
            case "unwritten:help" -> Kind.HELP;
            case "unwritten:sacrifice" -> Kind.SACRIFICE;
            default -> null;
        };
    }
    static int duration(Kind kind) { return kind == Kind.HELP ? 240 : 400; }
    static boolean canRemain(boolean eligible, boolean sameLevel, boolean intact, double distanceSquared) {
        return eligible && sameLevel && intact && Double.isFinite(distanceSquared)
                && distanceSquared >= 0 && distanceSquared <= RADIUS * RADIUS;
    }
    static int cue(Kind kind, int age) {
        if (age == 60) return 1;
        if (age == 140) return 2;
        if (kind == Kind.SACRIFICE && age == 280) return 3;
        return 0;
    }
    static boolean complete(Kind kind, int age) { return age >= duration(kind); }
    private ShrineTrialPolicy() {}
}
