package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class ConsultantHistoryService {
    private final ConsultantHistoryStore store;private final ObjectMapper mapper;private final String media;
    public ConsultantHistoryService(ConsultantHistoryStore store,ObjectMapper mapper,AppConstants constants){this.store=store;this.mapper=mapper;this.media=constants.mediaUrl;}
    public Map<String,Object> requests(Document actor,boolean bank,Map<String,Object> query){var page=ConsultantHistoryInput.page(query,false);var slice=store.requests(id(actor),bank,page);
        return new LinkedHashMap<>(Map.of("list",slice.rows().stream().map(r->ConsultantHistoryPayloads.request(r,bank,media,mapper)).toList(),"total",slice.total(),"page",page.page(),"limit",page.limit()));}
    public Map<String,Object> followUps(Document actor,String role,Map<String,Object> query){
        if(!Role.USER.equals(role)&&!Role.CONSULTANT.equals(role))throw new ConsultantHistoryInput.Rejected("Invalid history role");
        boolean consultant=Role.CONSULTANT.equals(role);if(!consultant&&"cons".equals(query.get("listFor")))throw new ConsultantHistoryInput.Rejected("History role does not match");
        var page=ConsultantHistoryInput.page(query,true);String search=ConsultantHistoryInput.string(query.get("search")).strip();if(search.length()>256)throw new ConsultantHistoryInput.Rejected("History search is too long");
        var slice=store.followUps(id(actor),consultant,search,page);return Map.of("total",slice.total(),"list",slice.rows().stream().map(r->ConsultantHistoryPayloads.followUp(r,media)).toList());
    }
    private ObjectId id(Document actor){if(actor==null||!(actor.get("_id") instanceof ObjectId id))throw new ConsultantHistoryInput.Rejected("Invalid token");return id;}
}
