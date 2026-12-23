package dev.liveauction.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class LiveAuctionApplication {

    public static void main(String[] args) {
        SpringApplication.run(LiveAuctionApplication.class, args);
    }
}
