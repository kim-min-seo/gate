package com.gate.reservation;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.util.UUID;

@Controller
public class ReservationController {
    private final ReservationService service;

    public ReservationController(ReservationService service) { this.service = service; }

    @GetMapping("/payment")
    public String paymentEntry(RedirectAttributes attributes) {
        attributes.addFlashAttribute("message", "시간대와 좌석을 선택한 뒤 결제를 진행해 주세요.");
        return "redirect:/slots";
    }

    @PostMapping("/payment")
    public String payment(@RequestParam(required=false) Long slotId, @RequestParam(required=false) java.util.List<Long> seatIds, jakarta.servlet.http.HttpSession session, org.springframework.ui.Model model, RedirectAttributes attributes) {
        Long userId = (Long) session.getAttribute("userId"); if (userId == null) return "redirect:/login";
        if (slotId == null) { attributes.addFlashAttribute("message", "날짜와 시간대를 먼저 선택해 주세요."); return "redirect:/slots"; }
        if (seatIds == null || seatIds.isEmpty() || seatIds.size() > 4) {
            attributes.addFlashAttribute("message", "좌석을 1~4개 선택한 뒤 예매해 주세요.");
            return "redirect:/slots/" + slotId + "/seats";
        }
        String orderId = "GATE-" + UUID.randomUUID();
        try { service.beginPaymentCheckout(slotId, seatIds, userId, orderId, 0); }
        catch (IllegalStateException failure) { attributes.addFlashAttribute("message", failure.getMessage()); return "redirect:/slots/" + slotId + "/seats"; }
        return checkoutView(slotId, seatIds, orderId, session, model);
    }

    private String checkoutView(Long slotId, java.util.List<Long> seatIds, String orderId,
                                jakarta.servlet.http.HttpSession session, org.springframework.ui.Model model) {
        if (session.getAttribute("paymentCustomerKey") == null) session.setAttribute("paymentCustomerKey", UUID.randomUUID().toString());
        model.addAttribute("customerKey", session.getAttribute("paymentCustomerKey"));
        model.addAttribute("slot", service.getSlot(slotId)); model.addAttribute("seatIds", seatIds);
        model.addAttribute("seatLabels",service.selectedSeatLabels(slotId,seatIds));
        model.addAttribute("orderId", orderId); model.addAttribute("amount", seatIds.size() * 10000);
        return "payment/checkout";
    }

    @PostMapping("/reservations/auto")
    public String auto(@RequestParam Long slotId, @RequestParam(defaultValue="1") int count, jakarta.servlet.http.HttpSession session, org.springframework.ui.Model model, RedirectAttributes attributes) {
        Long userId = (Long) session.getAttribute("userId");
        if (userId == null) return "redirect:/login";
        try {
            String orderId="GATE-" + UUID.randomUUID();
            var ids = service.beginPaymentCheckout(slotId, null, userId, orderId, count);
            return checkoutView(slotId, ids, orderId, session, model);
        }
        catch (IllegalStateException e) { attributes.addFlashAttribute("message", e.getMessage()); }
        return "redirect:/slots";
    }
}
