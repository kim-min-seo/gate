package com.gate.reservation;

import com.gate.seat.Seat;
import com.gate.seat.SeatRepository;
import com.gate.slot.Slot;
import com.gate.slot.SlotRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalAnswers.delegatesTo;

@SpringBootTest
class PaymentCheckoutPersistenceTest {
    @MockitoSpyBean StringRedisTemplate redis;
    @Autowired ReservationService service;
    @Autowired ReservationRepository reservations;
    @Autowired SlotRepository slots;
    @Autowired SeatRepository seats;

    @Test
    void failedOrderWritePreservesOriginalHoldAndRollsBackNewHold() {
        Slot slot = slots.save(new Slot("checkout-cache-test", 100, LocalDateTime.now().plusDays(2)));
        long userId = 860001L;
        String original = "cache-original-" + slot.getId();
        String failed = "cache-failed-" + slot.getId();
        ValueOperations<String,String> realValues = redis.opsForValue();
        try {
            service.ensureSeatInventory(slot.getId());
            var inventory = seats.findAllBySlotOrderByLabelAsc(slot).stream().map(Seat::getId).toList();
            var originalIds = inventory.subList(0, 4);
            var replacementIds = inventory.subList(4, 8);
            var replacementKey = "gate:payment:order:" + failed;

            assertEquals(originalIds, service.beginPaymentCheckout(slot.getId(), originalIds, userId, original, 0));
            assertNotNull(realValues.get("gate:payment:order:" + original));

            @SuppressWarnings("unchecked")
            ValueOperations<String,String> unavailable = mock(ValueOperations.class, delegatesTo(realValues));
            doThrow(new RedisConnectionFailureException("test")).when(unavailable)
                    .set(eq(replacementKey), anyString(), eq(Duration.ofMinutes(10)));
            doReturn(unavailable).when(redis).opsForValue();

            assertThrows(IllegalStateException.class,
                    () -> service.beginPaymentCheckout(slot.getId(), replacementIds, userId, failed, 0));

            var held = reservations.findByOrderIdAndUserId(original, userId);
            assertEquals(4, held.size());
            assertTrue(held.stream().allMatch(r -> r.getStatus() == ReservationStatus.HELD));
            assertTrue(reservations.findByOrderIdAndUserId(failed, userId).isEmpty());
            assertEquals(96, slots.findById(slot.getId()).orElseThrow().getRemaining());
            var occupied = seats.findAllBySlotOrderByLabelAsc(slot).stream()
                    .filter(Seat::isReserved).map(Seat::getId).collect(java.util.stream.Collectors.toSet());
            assertEquals(Set.copyOf(originalIds), occupied);
        } finally {
            redis.delete(List.of("gate:payment:order:" + original, "gate:payment:order:" + failed));
            reservations.deleteAll(reservations.findAll().stream()
                    .filter(item -> item.getSlot().getId().equals(slot.getId())).toList());
            seats.deleteAll(seats.findAllBySlotOrderByLabelAsc(slot));
            slots.delete(slot);
        }
    }
}
