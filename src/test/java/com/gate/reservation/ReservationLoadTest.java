package com.gate.reservation;

import com.gate.seat.SeatRepository;
import com.gate.slot.Slot;
import com.gate.slot.SlotRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class ReservationLoadTest {
    @Autowired SlotRepository slots;
    @Autowired SeatRepository seats;
    @Autowired ReservationService service;
    @Autowired ReservationRepository reservations;

    @Test
    void checkoutHoldsNeverExceedCapacity() throws Exception {
        Slot slot = slots.save(new Slot("checkout-load", 100, LocalDateTime.now().plusDays(2)));
        try {
            service.ensureSeatInventory(slot.getId());
            var seatIds = seats.findAllBySlotOrderByLabelAsc(slot).stream().map(seat -> seat.getId()).toList();
            var start = new CountDownLatch(1);
            var futures = new ArrayList<Future<Boolean>>();

            try (var pool = Executors.newFixedThreadPool(40)) {
                for (long user = 1; user <= 200; user++) {
                    long userId = user;
                    long seatId = seatIds.get((int) (user - 1) % seatIds.size());
                    futures.add(pool.submit(() -> {
                        start.await();
                        try {
                            service.beginCheckout(slot.getId(), List.of(seatId), userId, "load-" + userId, 0);
                            return true;
                        } catch (IllegalStateException rejected) {
                            assertEquals("이미 점유된 좌석입니다.", rejected.getMessage());
                            return false;
                        }
                    }));
                }
                long begin = System.nanoTime();
                start.countDown();
                int accepted = 0;
                for (var result : futures) if (result.get(30, TimeUnit.SECONDS)) accepted++;
                long elapsed = (System.nanoTime() - begin) / 1_000_000;
                var holds = reservations.findAll().stream()
                        .filter(item -> item.getSlot().getId().equals(slot.getId())).toList();
                int remaining = slots.findById(slot.getId()).orElseThrow().getRemaining();

                assertEquals(100, accepted);
                assertEquals(100, holds.size());
                assertEquals(100, holds.stream().map(item -> item.getSeat().getId()).distinct().count());
                assertEquals(100, holds.stream().filter(item -> item.getStatus() == ReservationStatus.HELD).count());
                assertEquals(0, remaining);
                System.out.printf("CHECKOUT LOAD: requests=200 accepted=%d conflicts=%d holds=%d remaining=%d elapsedMs=%d%n",
                        accepted, 200 - accepted, holds.size(), remaining, elapsed);
            }
        } finally {
            reservations.deleteAll(reservations.findAll().stream()
                    .filter(item -> item.getSlot().getId().equals(slot.getId())).toList());
            seats.deleteAll(seats.findAllBySlotOrderByLabelAsc(slot));
            slots.delete(slot);
        }
    }
}
