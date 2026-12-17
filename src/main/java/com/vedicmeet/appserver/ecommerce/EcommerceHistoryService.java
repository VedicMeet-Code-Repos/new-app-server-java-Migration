package com.vedicmeet.appserver.ecommerce;

import com.mongodb.MongoException;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.math.BigInteger;
import java.time.Clock;
import java.util.*;
import java.util.regex.Pattern;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Service
public class EcommerceHistoryService {
    private final EcommerceHistoryStore reads;
    private final EcommerceOrderFinanceStore finance;
    private final EcommerceOrderModels models;
    private final EcommerceWalletService admission;
    private final boolean enabled,approved;
    private final String owner;
    private final Clock clock;
    @Autowired public EcommerceHistoryService(EcommerceHistoryStore reads,EcommerceOrderFinanceStore finance,EcommerceOrderModels models,EcommerceWalletService admission,@Value("${vedicmeet.ecommerce.orders-enabled:false}")boolean enabled,@Value("${vedicmeet.ecommerce.orders-review-approved:false}")boolean approved,@Value("${vedicmeet.ownership.ecommerce-orders:}")String owner){this(reads,finance,models,admission,enabled,approved,owner,Clock.systemUTC());}
    public EcommerceHistoryService(EcommerceHistoryStore reads,EcommerceOrderFinanceStore finance,EcommerceOrderModels models,EcommerceWalletService admission,boolean enabled,boolean approved,String owner,Clock clock){this.reads=reads;this.finance=finance;this.models=models;this.admission=admission;this.enabled=enabled;this.approved=approved;this.owner=owner;this.clock=clock;}
    public void requireOwnership(){if(!enabled||!approved||!"java".equals(owner))throw new Rejected("Java e-commerce order management is disabled");admission.requireOwnership();}
    @PostConstruct public void validateActivation(){if(enabled)requireOwnership();}
    private void actor(EcommerceCartEngine.Actor actor){if(actor==null||actor.id()==null||!"user".equals(actor.role()))throw new Rejected("USER_NOT_FOUND");}
    public Map<String,Object> list(Map<String,Object> input,EcommerceCartEngine.Actor actor){requireOwnership();actor(actor);int page=integer(input.get("page"),1),limit=integer(input.get("limit"),20);long offset=((long)page-1)*limit;if(limit>500||offset>10_000_000)throw new Rejected("INVALID_ORDER_PAGINATION");var result=reads.list(actor.id(),(int)offset,limit);List<Map<String,Object>> list=new ArrayList<>();for(Document row:result.rows())list.add(render(row,actor));return Map.of("list",list,"total",result.total());}
    public Map<String,Object> detail(Object rawId,EcommerceCartEngine.Actor actor){requireOwnership();actor(actor);ObjectId id=id(rawId);if(id==null)throw new Rejected("ORDER_NOT_FOUND");return render(reads.owned(id,actor.id()),actor);}
    private Map<String,Object> render(Document original,EcommerceCartEngine.Actor actor){Document result=original;ObjectId id=original.getObjectId("_id");try{if(EcommerceSharePlan.action(original)!=EcommerceSharePlan.Action.NONE)result=settle(id,actor);}catch(RuntimeException failed){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Store order share settlement deferred; review order={}",id);try{result=reads.owned(id,actor.id());}catch(RuntimeException unavailable){result=original;}}return models.json(result,new Date(clock.millis()));}
    private Document settle(ObjectId id,EcommerceCartEngine.Actor actor){for(int attempt=0;;attempt++){try{return finance.settle(id,actor,new Date(clock.millis()));}catch(RuntimeException failed){boolean abort=false,unknown=false;for(Throwable c=failed;c!=null;c=c.getCause())if(c instanceof MongoException m){abort|=m.hasErrorLabel("TransientTransactionError");unknown|=m.hasErrorLabel("UnknownTransactionCommitResult");}if(unknown||!abort||attempt>=4)throw failed;}}}
    static int integer(Object raw,int fallback){String text=string(first(raw,fallback)).strip();var match=Pattern.compile("^[+-]?\\d+").matcher(text);if(!match.find())throw new Rejected("INVALID_ORDER_PAGINATION");try{BigInteger number=new BigInteger(match.group());if(number.compareTo(BigInteger.ONE)<0)return 1;return number.intValueExact();}catch(ArithmeticException invalid){throw new Rejected("INVALID_ORDER_PAGINATION");}}
}
