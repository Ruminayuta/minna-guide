package jp.kotk.guide;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import static jp.kotk.guide.Library.*;

final class StepTools {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Set<String> TYPES=Set.of("scale","cost","share","packs","formula","check","branch","photo");

    static String validate(String source) {
        if(source==null)return "[]";
        require(source.length()<=540000);
        JsonNode list;
        try { list=JSON.readTree(source); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        }
        require(list!=null && list.isArray() && list.size()<=8);
        boolean checked=false,photo=false;
        for(JsonNode t:list) {
            String type=t.path("type").asText();
            require(TYPES.contains(type) && valid(t.path("title").asText(),100));
            JsonNode rows=t.path("rows");
            require(rows.isArray() && rows.size()<=20);
            if(type.equals("photo")) {
                require(!photo && rows.size()<=10);
                photo=true;
                String image=t.path("image").asText();
                require(image.length()<=480000 && image.startsWith("data:image/jpeg;base64,/9j/"));
                for(JsonNode mark:rows) {
                    require(Set.of("circle","arrow").contains(mark.path("shape").asText()));
                    require(number(mark,"x",false,0)<=1 && number(mark,"y",false,0)<=1);
                    require(valid(mark.path("help").asText(),160));
                }
                continue;
            }
            if(type.equals("share") || type.equals("packs")) {
                number(t,"total",true,0);
                number(t,"size",true,1);
            } else require(!rows.isEmpty());
            if(type.equals("scale"))number(t,"base",true,1);
            if(type.equals("formula"))require(rows.size()>=2);
            if(type.equals("check")) {require(!checked);checked=true;}
            for(JsonNode row:rows) {
                require(valid(row.path("label").asText(),100));
                switch(type) {
                    case "cost" -> {number(row,"price",true,0);number(row,"qty",true,0);}
                    case "scale" -> {number(row,"amount",false,0);require(valid(row.path("unit").asText(),100));}
                    case "formula" -> {
                        require(Set.of("＋","−","×","÷").contains(row.path("op").asText()));
                        number(row,"amount",false,0);
                    }
                    case "branch" -> require(valid(row.path("help").asText(),500));
                    case "check" -> check(row);
                    default -> require(false);
                }
            }
        }
        return list.toString();
    }

    static boolean hasCheck(String tools) {
        try {
            for(JsonNode t:JSON.readTree(tools))if(t.path("type").asText().equals("check"))return true;
            return false;
        } catch(com.fasterxml.jackson.core.JsonProcessingException e) {throw new IllegalStateException(e);}
    }

    static String photoLabel(String tools,int index) {
        try {
            for(JsonNode t:JSON.readTree(tools)) {
                if(!t.path("type").asText().equals("photo"))continue;
                require(index>=0 && index<=t.path("rows").size());
                return index==0?"写真":"写真の目印 "+index;
            }
        } catch(com.fasterxml.jackson.core.JsonProcessingException ignored) { }
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
    }

    private static void check(JsonNode row) {
        String kind=row.path("kind").asText();
        require(Set.of("file","text","number").contains(kind));
        for(String k:List.of("ext","name","mb","min","max","prefix","hint","format"))
            require(row.path(k).isTextual() && row.get(k).asText().length()<=100);
        if(kind.equals("file")) {
            if(!row.get("mb").asText().isEmpty())number(row,"mb",false,0.000001);
            return;
        }
        double min=row.get("min").asText().isEmpty()?0:number(row,"min",kind.equals("text"),0);
        if(!row.get("max").asText().isEmpty())number(row,"max",kind.equals("text"),min);
    }

    private static double number(JsonNode t,String k,boolean whole,double min) {
        double n=t.path(k).asDouble(Double.NaN);
        require(n>=min && n<=1_000_000_000 && (!whole||n==Math.floor(n)));
        return n;
    }
}
