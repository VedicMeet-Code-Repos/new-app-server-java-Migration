package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.integrations.HttpJsonClient;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import java.util.*;
import static com.vedicmeet.appserver.payment.PaymentReceiptPlan.Channel;

/** Dedicated, bounded transports. No exception/provider body or recipient is logged/persisted. */
@Component
public class PaymentReceiptDelivery {
    private final boolean mailEnabled,cleverEnabled;
    private final String from,baseUrl,accountId,passcode;
    private final JavaMailSender mail;
    private final HttpJsonClient http;
    private final ObjectMapper mapper;
    @Autowired
    public PaymentReceiptDelivery(HttpJsonClient http,ObjectMapper mapper,
            @Value("${vedicmeet.payment.receipts.mail-enabled:false}") boolean mailEnabled,
            @Value("${vedicmeet.payment.receipts.clevertap-enabled:false}") boolean cleverEnabled,
            @Value("${vedicmeet.payment.receipts.smtp.host:}") String host,
            @Value("${vedicmeet.payment.receipts.smtp.port:587}") int port,
            @Value("${vedicmeet.payment.receipts.smtp.username:}") String username,
            @Value("${vedicmeet.payment.receipts.smtp.password:}") String password,
            @Value("${vedicmeet.payment.receipts.smtp.from:}") String from,
            @Value("${vedicmeet.payment.receipts.clevertap.url:}") String baseUrl,
            @Value("${vedicmeet.payment.receipts.clevertap.account-id:}") String accountId,
            @Value("${vedicmeet.payment.receipts.clevertap.passcode:}") String passcode){
        this(mailEnabled,cleverEnabled,configuredSender(mailEnabled,host,port,username,password),from,http,mapper,baseUrl,accountId,passcode);
    }
    /** Explicit fake transport seam; does not relax the production constructor's TLS/config rules. */
    PaymentReceiptDelivery(boolean mailEnabled,boolean cleverEnabled,JavaMailSender mail,String from,HttpJsonClient http,ObjectMapper mapper,String baseUrl,String accountId,String passcode){
        this.mailEnabled=mailEnabled;this.cleverEnabled=cleverEnabled;this.mail=mail;this.from=from;this.http=http;this.mapper=mapper;
        this.baseUrl=baseUrl;this.accountId=accountId;this.passcode=passcode;
    }
    public boolean enabled(Channel c){return c==Channel.EMAIL?mailEnabled:cleverEnabled;}
    public boolean ready(Channel c){return c==Channel.EMAIL?mailEnabled&&mail!=null&&address(from):cleverEnabled&&http!=null
            &&baseUrl!=null&&baseUrl.matches("https://(?:[a-z0-9-]+\\.)?api\\.clevertap\\.com/1/upload")&&!blank(accountId)&&!blank(passcode);}
    public record Prepared(PaymentReceiptPlan plan,String html){@Override public String toString(){return "PreparedReceiptDelivery[redacted]";}}
    public Prepared prepare(PaymentReceiptPlan plan){
        if(!ready(plan.channel()))throw new PaymentReceiptStore.Retry();
        if(plan.channel()==Channel.EMAIL){
            if(!address(plan.email()))throw new PaymentReceiptStore.Review("RECIPIENT_INVALID");
            return new Prepared(plan,PaymentReceiptPayloads.render(plan.payload()));
        }
        if(plan.identity()==null||!plan.identity().matches("[0-9]{6,16}"))throw new PaymentReceiptStore.Review("ANALYTICS_IDENTITY_INVALID");
        return new Prepared(plan,null);
    }
    /** Called only after the durable SENDING reservation commits. Any uncertain outcome is review. */
    public void send(Prepared prepared){
        PaymentReceiptPlan plan=prepared.plan();
        try{
            if(plan.channel()==Channel.EMAIL){
                var message=mail.createMimeMessage();var helper=new MimeMessageHelper(message,false,"UTF-8");
                helper.setFrom(from);helper.setTo(plan.email());helper.setSubject("Vedic meet invoice");helper.setText(prepared.html(),true);
                // Correlation only, NOT a claim of provider exactly-once/idempotency.
                message.setHeader("X-VedicMeet-Receipt-Id",plan.id());mail.send(message);
            }else{
                Map<String,Object> record=new LinkedHashMap<>();record.put("identity",plan.identity());record.put("type","event");record.put("evtName","WALLET_RECHARGE");record.put("evtData",plan.event());
                String response=http.post(baseUrl,Map.of("X-CleverTap-Account-Id",accountId,"X-CleverTap-Passcode",passcode),mapper.writeValueAsString(Map.of("d",List.of(record))));
                var ack=mapper.readTree(response);
                if(ack==null||!"success".equals(ack.path("status").asText())||!ack.path("processed").isIntegralNumber()||ack.path("processed").asLong()!=1
                        ||!ack.path("unprocessed").isArray()||!ack.path("unprocessed").isEmpty())throw new IllegalStateException();
            }
        }catch(Exception unknown){if(unknown instanceof InterruptedException)Thread.currentThread().interrupt();throw PaymentReceiptPayloads.failure("DELIVERY_NOT_ACKNOWLEDGED");}
    }
    static JavaMailSenderImpl configuredSender(boolean enabled,String host,int port,String username,String password){
        if(!enabled||blank(host)||!host.matches("[A-Za-z0-9.-]{1,253}")||(port!=587&&port!=465)||blank(username)||blank(password))return null;
        var sender=new JavaMailSenderImpl();sender.setHost(host);sender.setPort(port);sender.setUsername(username);sender.setPassword(password);sender.setDefaultEncoding("UTF-8");
        var props=sender.getJavaMailProperties();props.put("mail.smtp.auth","true");props.put("mail.smtp.connectiontimeout","5000");props.put("mail.smtp.timeout","5000");props.put("mail.smtp.writetimeout","5000");
        props.put("mail.smtp.ssl.checkserveridentity","true");props.put("mail.smtp.ssl.enable",String.valueOf(port==465));
        props.put("mail.smtp.starttls.enable",String.valueOf(port!=465));props.put("mail.smtp.starttls.required",String.valueOf(port!=465));return sender;
    }
    private static boolean address(String value){
        if(blank(value)||value.length()>254||value.indexOf('\r')>=0||value.indexOf('\n')>=0)return false;
        try{InternetAddress a=new InternetAddress(value,true);a.validate();return a.getPersonal()==null&&value.equals(a.getAddress());}catch(Exception invalid){return false;}
    }
    private static boolean blank(String s){return s==null||s.isBlank();}
}
