package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.time.Instant;
import java.util.*;

/** Only coercions required by the pinned catalog; not a general JavaScript interpreter. */
public final class EcommerceValues {
    private EcommerceValues(){}
    public static boolean truthy(Object v){return v!=null&&!Boolean.FALSE.equals(v)&&!(v instanceof String s&&s.isEmpty())&&!(v instanceof Number n&&(n.doubleValue()==0||Double.isNaN(n.doubleValue())));}
    public static Object first(Object... values){for(Object value:values)if(truthy(value))return value;return "";}
    public static String string(Object value){if(value==null)return "null";if(value instanceof ObjectId id)return id.toHexString();if(value instanceof Map<?,?>)return "[object Object]";if(value instanceof List<?> list)return String.join(",",list.stream().map(v->v==null?"":string(v)).toList());if(value instanceof Number n&&Double.isFinite(n.doubleValue())&&n.doubleValue()==Math.rint(n.doubleValue())&&Math.abs(n.doubleValue())<1e16)return Long.toString(n.longValue());return String.valueOf(value);}
    public static double number(Object value){if(value==null)return 0;if(value instanceof Number n)return n.doubleValue();if(value instanceof Boolean b)return b?1:0;if(value instanceof Date d)return d.getTime();String text=string(value).strip();if(text.isEmpty())return 0;try{if(text.matches("(?i)0x[0-9a-f]+"))return new java.math.BigInteger(text.substring(2),16).doubleValue();if(text.matches("(?i)0b[01]+"))return new java.math.BigInteger(text.substring(2),2).doubleValue();if(text.matches("(?i)0o[0-7]+"))return new java.math.BigInteger(text.substring(2),8).doubleValue();return Double.parseDouble(text);}catch(RuntimeException invalid){return Double.NaN;}}
    public static Number numeric(double value){if(!Double.isFinite(value))throw new Rejected("INVALID_STORED_PRICE");if(value==Math.rint(value)&&value>=Integer.MIN_VALUE&&value<=Integer.MAX_VALUE)return (int)value;return value;}
    public static ObjectId id(Object value){if(value instanceof ObjectId oid)return oid;if(value instanceof String text&&ObjectId.isValid(text))return new ObjectId(text);return null;}
    public static Date date(Object value){if(value==null)return null;if(value instanceof Date d)return d;if(value instanceof Number n)return new Date(n.longValue());return Date.from(Instant.parse(string(value)));}
    public static String platform(Object value){String p=string(first(value)).toLowerCase(Locale.ROOT);return p.contains("ios")?"ios":p.contains("android")?"android":"default";}
    public static List<?> list(Object value){return value instanceof List<?> list?list:List.of();}
    public static ObjectId categoryId(Map<String,Object> product){Object value=product.get("categoryId");return id(value instanceof Map<?,?> map?map.get("_id"):value);}
    public static final class Rejected extends IllegalArgumentException{public Rejected(String message){super(message);}}
}
