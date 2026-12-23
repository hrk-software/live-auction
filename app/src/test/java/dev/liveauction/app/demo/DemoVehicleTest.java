package dev.liveauction.app.demo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DemoVehicleTest {

    @Test
    void everyNameSaysTheBodyStyle() {
        assertThat(DemoVehicle.ALL).hasSize(12)
                .allMatch(vehicle -> vehicle.name().matches(".* (SUV|Pickup|Van|Hatchback|Coupe|Sedan)"));
    }
}
