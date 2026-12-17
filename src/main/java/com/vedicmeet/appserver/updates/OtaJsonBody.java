package com.vedicmeet.appserver.updates;

import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.TextNode;

/** Node res.json is not Spring's nullable/string response shortcut. Never apply globally. */
final class OtaJsonBody {
    private OtaJsonBody(){}
    static Object of(Object value){
        if(value==null)return NullNode.getInstance();
        if(value instanceof String text)return TextNode.valueOf(text);
        return value;
    }
}
