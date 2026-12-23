package dev.liveauction.app.lots;

import java.util.List;

public record LotPage(List<Lot> items, long total) {
}
