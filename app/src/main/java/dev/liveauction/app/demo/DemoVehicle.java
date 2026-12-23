package dev.liveauction.app.demo;

import java.util.List;

/**
 * Invented vehicles. The makes and models do not exist, and neither do the sellers.
 * Each name says the body style, because the site picks its drawing from that word.
 */
record DemoVehicle(int year, String name, int miles, String damage, long startingDollars, long reserveDollars,
                   int minutes, String description) {

    /** {@code minutes} is how long the auction runs. Reserve 0 means it sells at any price. */
    static final List<DemoVehicle> ALL = List.of(
            new DemoVehicle(2019, "Corvane Ridge SUV", 61_240, "Hail", 2_500, 9_500, 5,
                    "Dents on the roof and hood. Glass is intact. Runs and drives."),
            new DemoVehicle(2021, "Halden Pell Hatchback", 28_915, "Front end", 900, 5_200, 8,
                    "Bumper and radiator need replacing. Engine starts."),
            new DemoVehicle(2016, "Tamarack Hauler Pickup", 118_430, "None reported", 1_500, 0, 11,
                    "Fleet truck with service records. Tow package."),
            new DemoVehicle(2020, "Brisk Amp Sedan", 40_077, "Rear end", 3_000, 11_000, 14,
                    "Electric. Battery test passed. Trunk lid does not close."),
            new DemoVehicle(2014, "Osmond Fenn Sedan", 142_600, "Normal wear", 400, 0, 17,
                    "One owner. Small tear in the driver seat."),
            new DemoVehicle(2022, "Corvane Harrow SUV", 19_380, "Side", 5_000, 18_500, 20,
                    "Both right doors damaged. No airbag deployed."),
            new DemoVehicle(2018, "Lindqvist Touring Coupe", 54_812, "None reported", 4_000, 13_000, 23,
                    "Clean interior, two keys."),
            new DemoVehicle(2012, "Halden Work Van", 187_950, "Mechanical", 300, 0, 26,
                    "Does not start. Sold with shelves and ladder rack."),
            new DemoVehicle(2017, "Pinecrest Family Van", 96_204, "Water", 700, 3_800, 29,
                    "Water reached the floor mats. Electronics not tested."),
            new DemoVehicle(2023, "Brisk Ohm Hatchback", 8_150, "Front end", 4_500, 14_000, 33,
                    "Electric. Hood and left headlight damaged."),
            new DemoVehicle(2015, "Tamarack Burl SUV", 103_377, "Vandalism", 1_200, 6_000, 37,
                    "Broken side window and scratched paint. Runs and drives."),
            new DemoVehicle(2020, "Lindqvist Solveig Coupe", 22_694, "None reported", 6_000, 21_000, 42,
                    "Garage kept. New tires."));
}
