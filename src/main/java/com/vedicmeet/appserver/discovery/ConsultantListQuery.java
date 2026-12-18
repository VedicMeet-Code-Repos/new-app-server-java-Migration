package com.vedicmeet.appserver.discovery;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.regex.Pattern;

/** Query construction/coercions for the pinned consultantList method, not a general JS runtime. */
final class ConsultantListQuery {
    private ConsultantListQuery() {}
    private static final Pattern INTEGER_PREFIX = Pattern.compile("^[+-]?(?:0[xX][0-9a-fA-F]+|[0-9]+)");
    private static final Pattern DECIMAL = Pattern.compile("[+-]?(?:(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)");
    private static final Map<String,List<String>> LANGUAGES = Map.ofEntries(
        Map.entry("en",List.of("english","en","English")),Map.entry("english",List.of("english","en","English")),
        Map.entry("hi",List.of("hindi","hi","Hindi")),Map.entry("hindi",List.of("hindi","hi","Hindi")),
        Map.entry("kn",List.of("kannada","kn","Kannada")),Map.entry("kannada",List.of("kannada","kn","Kannada")),
        Map.entry("te",List.of("telugu","te","Telugu")),Map.entry("telugu",List.of("telugu","te","Telugu")),
        Map.entry("ta",List.of("tamil","ta","Tamil")),Map.entry("tamil",List.of("tamil","ta","Tamil")),
        Map.entry("mr",List.of("marathi","mr","Marathi")),Map.entry("marathi",List.of("marathi","mr","Marathi")));

    record Parameters(Document match, double skip, double limit, List<?> languages, List<String> problems, String mode) {}
    static Parameters parameters(Map<String,Object> input) {
        double page=parseInt(input.getOrDefault("page",1)),limit=parseInt(input.getOrDefault("limit",10));
        Object rawProblems=input.getOrDefault("problems",List.of());
        List<?> raw=rawProblems instanceof List<?> l?l:truthy(rawProblems)?Collections.singletonList(rawProblems):List.of();
        List<String> problems=new ArrayList<>();
        for(Object value:raw) if(value instanceof String s&&!trim(s).isEmpty()) {
            String text=trim(s);problems.add(text.substring(0,1).toUpperCase(Locale.ROOT)+text.substring(1).toLowerCase(Locale.ROOT));
        }
        Object language=input.getOrDefault("language","en"),effective=truthy(language)?language:"en";
        if(!(effective instanceof String))throw new IllegalArgumentException("(language || \"en\").toLowerCase is not a function");
        String lower=trim(((String)effective).toLowerCase(Locale.ROOT));
        List<?> languages=LANGUAGES.containsKey(lower)?LANGUAGES.get(lower):Collections.singletonList(language);
        Document match=new Document("status",true).append("isDeleted",false).append("isAdminVerify",true);
        Object search=input.getOrDefault("search","");
        if(search!=null) {
            if(!(search instanceof String))throw new IllegalArgumentException("search?.trim is not a function");
            if(!trim((String)search).isEmpty())match.put("$or",List.of(new Document("accountName",new Document("$regex",search).append("$options","i"))));
        }
        Object filter=input.getOrDefault("filter",Map.of());
        if(filter==null)throw new IllegalArgumentException("Cannot read properties of null (reading 'gender')");
        for(String key:List.of("gender","language","skills")) {
            Object value=property(filter,key);
            if(truthy(value))match.put(key.equals("gender")?"details.gender":key.equals("skills")?"expertise":key,new Document("$in",value));
        }
        Object expertise=property(filter,"expertise");
        if(truthy(expertise)) {
            boolean all;
            if(expertise instanceof List<?> l)all=l.contains("All");
            else if(expertise instanceof String s)all=s.contains("All");
            else throw new IllegalArgumentException("filter.expertise.includes is not a function");
            if(!all)match.put("expertise",new Document("$in",expertise));
        }
        Object online=property(filter,"isOnline"),boost=input.getOrDefault("boostType","");
        if(Boolean.TRUE.equals(online)||"true".equals(online)) {
            if(!truthy(boost))throw new IllegalArgumentException("BOOST_TYPE_REQUIRE");
            if("CHAT".equals(boost))match.put("sessionsStatus.isChatLive",true);
            if("CALL".equals(boost))match.put("sessionsStatus.isVoiceLive",true);
            if("VIDEO".equals(boost))match.put("sessionsStatus.isVideoLive",true);
        }
        Object type=input.get("ConsultType");
        String mode=type instanceof String s?trim(s).toUpperCase(Locale.ROOT):"";
        if(!Set.of("CALL","CHAT").contains(mode))mode="";
        return new Parameters(match,(page-1)*limit,limit,languages,problems,mode);
    }
    static List<Document> pipeline(Parameters p,List<ObjectId> busy) {return pipeline(p,busy,false);}
    /** nodeDrift = Node 554e0d9: the weekly/repeat/busy-time ranking fields are gone and isTop breaks ties. */
    static List<Document> pipeline(Parameters p,List<ObjectId> busy,boolean nodeDrift) {
        Object live=p.mode.equals("CALL")?op("$eq","$sessionsStatus.isVoiceLive",true)
            :p.mode.equals("CHAT")?op("$eq","$sessionsStatus.isChatLive",true)
            :op("$or",op("$eq","$sessionsStatus.isChatLive",true),op("$eq","$sessionsStatus.isVoiceLive",true));
        Object rank=null;
        if(!p.mode.isEmpty()) {
            String field=p.mode.equals("CALL")?"$serviceModes.audio":"$serviceModes.chat";
            rank=new Document("$convert",new Document("input",op("$ifNull",field,field)).append("to","int").append("onError",null).append("onNull",null));
        }
        Object positive=rank==null?null:op("$and",op("$ne",rank,null),op("$gt",rank,0));
        Document fields=new Document("rankingPriority",rank==null?1:cond(positive,0,1))
            .append("sortRank",rank==null?999999999:cond(positive,rank,999999999))
            .append("sortPriority",cond(live,cond(op("$in","$_id",busy),1,0),2))
            .append("problemPriority",cond(p.problems.isEmpty()?false:matches("$expertise",p.problems),0,1))
            .append("languagePriority",cond(matches("$language",p.languages),0,1));
        if(!nodeDrift)for(String field:List.of("WeeklyCallOnline","WeeklyChatOnline","repeatCustomerCount","newCustomerCount","loyalCustomerCount","busyTimeMinutes","queryConversionCount"))
            fields.put(field,op("$ifNull","$"+field,0));
        fields.put("tag","$details.tag");
        Document sort=new Document("sortPriority",1).append("rankingPriority",1).append("sortRank",1);
        if(nodeDrift) {
            sort.append("isTop",-1).append("languagePriority",1).append("problemPriority",1);
        } else {
            if(p.mode.equals("CALL"))sort.put("WeeklyCallOnline",-1);
            if(p.mode.equals("CHAT"))sort.put("WeeklyChatOnline",-1);
            sort.append("languagePriority",1).append("repeatCustomerCount",-1).append("newCustomerCount",-1)
                .append("queryConversionCount",-1).append("loyalCustomerCount",-1).append("problemPriority",1).append("busyTimeMinutes",-1);
        }
        return List.of(new Document("$match",p.match),new Document("$addFields",fields),
            new Document("$facet",new Document("list",List.of(new Document("$sort",sort),new Document("$skip",numeric(p.skip)),new Document("$limit",numeric(p.limit))))
                .append("count",List.of(new Document("$count","total")))));
    }
    private static Document matches(String field,List<?> values) {
        return cond(new Document("$isArray",field),op("$gt",new Document("$size",op("$setIntersection",field,values)),0),op("$in",field,values));
    }
    private static Document cond(Object condition,Object yes,Object no) {
        return new Document("$cond",new Document("if",condition).append("then",yes).append("else",no));
    }
    private static Document op(String name,Object... values) {return new Document(name,Arrays.asList(values));}
    static Object property(Object value,String key) {
        if(value instanceof Map<?,?> m)return m.get(key);
        if(value instanceof List<?> l) {
            if(key.equals("length"))return l.size();
            try{int i=Integer.parseInt(key);return i>=0&&i<l.size()?l.get(i):null;}catch(NumberFormatException ignored){return null;}
        }
        return null;
    }
    static boolean hasProperty(Object value,String key) {
        if(value instanceof Map<?,?> m)return m.containsKey(key);
        if(value instanceof List<?> l){if(key.equals("length"))return true;try{int i=Integer.parseInt(key);return i>=0&&i<l.size();}catch(NumberFormatException ignored){return false;}}
        return false;
    }
    static boolean truthy(Object value) {
        return value!=null&&!Boolean.FALSE.equals(value)&&!(value instanceof String s&&s.isEmpty())
            &&!(value instanceof Number n&&(n.doubleValue()==0||Double.isNaN(n.doubleValue())));
    }
    static String trim(String text) {return text.replaceAll("^[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+|[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+$","");}
    static String string(Object value) {
        if(value==null)return "null";
        if(value instanceof ObjectId id)return id.toHexString();
        if(value instanceof List<?> list)return String.join(",",list.stream().map(v->v==null?"":string(v)).toList());
        if(value instanceof Map<?,?>)return "[object Object]";
        if(value instanceof Number n) {
            double d=n.doubleValue();if(!Double.isFinite(d))return Double.isNaN(d)?"NaN":d<0?"-Infinity":"Infinity";
            if(d==0)return "0";
            if(Math.abs(d)>=1e21||Math.abs(d)<1e-6)return Double.toString(d).replace(".0E","E").replace("E-","e-").replace("E","e+");
            return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
        }
        return String.valueOf(value);
    }
    static double parseInt(Object value) {
        String text=trim(string(value));
        String unsignedText=text.replaceFirst("^[+-]","");
        if((unsignedText.startsWith("0x")||unsignedText.startsWith("0X"))
            &&(unsignedText.length()<3||Character.digit(unsignedText.charAt(2),16)<0))return Double.NaN;
        var match=INTEGER_PREFIX.matcher(text);
        if(!match.find())return Double.NaN;
        String prefix=match.group();boolean minus=prefix.startsWith("-");String unsigned=prefix.replaceFirst("^[+-]","");
        try {
            if(unsigned.startsWith("0x")||unsigned.startsWith("0X"))return (minus?-1:1)*new BigInteger(unsigned.substring(2),16).doubleValue();
            return Double.parseDouble(prefix);
        }catch(NumberFormatException invalid){return Double.NaN;}
    }
    static double number(Object value) {
        if(value==null)return 0;if(value instanceof Number n)return n.doubleValue();if(value instanceof Boolean b)return b?1:0;
        String text=trim(string(value));if(text.isEmpty())return 0;
        try{
            if(text.matches("0[xX][0-9a-fA-F]+"))return new BigInteger(text.substring(2),16).doubleValue();
            if(text.matches("0[bB][01]+"))return new BigInteger(text.substring(2),2).doubleValue();
            if(text.matches("0[oO][0-7]+"))return new BigInteger(text.substring(2),8).doubleValue();
            if(Set.of("Infinity","+Infinity","-Infinity").contains(text)||DECIMAL.matcher(text).matches())return Double.parseDouble(text);
        }catch(NumberFormatException ignored){}
        return Double.NaN;
    }
    static Number numeric(double value) {
        if(Double.isFinite(value)&&value==Math.rint(value)) {
            if(value>=Integer.MIN_VALUE&&value<=Integer.MAX_VALUE)return (int)value;
            if(Math.abs(value)<=9007199254740991d)return (long)value;
        }
        return value;
    }
    static Object add(Object left,double right) {
        if(left instanceof String)return string(left)+string(right);
        double result=number(left)+right;
        return Double.isFinite(result)?numeric(result):null; // Express JSON.stringify(nonfinite) -> null
    }
}
