package com.gate.reservation;

import java.time.LocalDateTime;
import java.util.*;

/** Read model: cancellation acts on an entire order, so the UI groups its seats. */
public class ReservationOrderView {
    private final List<Reservation> items;
    private ReservationOrderView(List<Reservation> items){this.items=List.copyOf(items);}
    public List<Reservation> getItems(){return items;}
    public Reservation getFirst(){return items.getFirst();}
    public Long getCancellationId(){
        if(!getFirst().getSlot().getStartsAt().isAfter(LocalDateTime.now())) return null;
        return items.stream().filter(r -> r.getStatus()==ReservationStatus.HELD || r.getStatus()==ReservationStatus.CONFIRMED)
                .map(Reservation::getId).filter(Objects::nonNull).findFirst().orElse(null);
    }
    public static List<ReservationOrderView> group(List<Reservation> reservations){
        Map<String,List<Reservation>> groups=new LinkedHashMap<>();
        for(var item:reservations){
            String key=item.getOrderId()==null ? "legacy:"+item.getId() : "order:"+item.getOrderId();
            groups.computeIfAbsent(key,ignored -> new ArrayList<>()).add(item);
        }
        return groups.values().stream().map(ReservationOrderView::new).toList();
    }
}
