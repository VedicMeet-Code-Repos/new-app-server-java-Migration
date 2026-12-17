package com.vedicmeet.appserver.ecommerce;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Instance-local operational controls,not a substitute for fleet drain/ownership handoff. */
@Component
public class EcommerceShipmentControl {
    private final boolean admission,dispatch;
    public EcommerceShipmentControl(@Value("${vedicmeet.ecommerce.shipping-admission-enabled:false}")boolean admission,@Value("${vedicmeet.ecommerce.shipping-dispatch-enabled:false}")boolean dispatch){this.admission=admission;this.dispatch=dispatch;}
    public void requireAdmission(){if(!admission)throw new Rejected("SHIPMENT_ADMISSION_DISABLED");}
    public void requireDispatch(){if(!dispatch)throw new Rejected("SHIPMENT_DISPATCH_DISABLED");}
    public boolean dispatchAllowed(){return dispatch;}
}
