package dev.liveauction.app.lots;

/** The public name of a bidder on one lot: "Bidder 1" is whoever bid first. */
public final class Alias {

    private Alias() {
    }

    public static String of(int number) {
        return "Bidder " + number;
    }
}
