package com.gate.reservation;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckoutValidationTest {
    @Test void missingSeatSelectionRedirectsWithMessageWithoutCreatingOrder(){
        var service=mock(ReservationService.class);
        var controller=new ReservationController(service);
        var session=new MockHttpSession();session.setAttribute("userId",1L);
        var flash=new RedirectAttributesModelMap();
        assertEquals("redirect:/slots/1/seats",controller.payment(1L,null,session,new ExtendedModelMap(),flash));
        assertTrue(flash.getFlashAttributes().containsKey("message"));verifyNoInteractions(service);
    }
    @Test void directPaymentUrlRedirectsToSlots(){
        var controller=new ReservationController(mock(ReservationService.class));
        assertEquals("redirect:/slots",controller.paymentEntry(new RedirectAttributesModelMap()));
    }
}
