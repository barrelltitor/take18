package dev.titor.toolkit;

import java.util.*;

/** Names belong to a layer. An instrument filter never changes the audio mix. */
final class LayerTags {
    static final int NAME_LIMIT=48,INSTRUMENT_LIMIT=32;
    static String clean(String raw,int limit){
        String s=raw.replace('\n',' ').replace('\r',' ').replace('\t',' ').trim();
        if(s.length()<=limit)return s;
        int end=Character.isHighSurrogate(s.charAt(limit-1))?limit-1:limit;
        return s.substring(0,end).trim();
    }
    static List<String> instruments(List<Timeline.Take> tracks){
        Set<String> names=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for(Timeline.Take t:tracks)names.add(t.instrument);
        return new ArrayList<>(names);
    }
    // null shows everything, "" shows the recordings without an instrument.
    static boolean matches(Timeline.Take take,String filter){
        return filter==null||take.instrument.equalsIgnoreCase(filter);
    }
    static String caption(String instrument){
        return instrument==null?"All instruments":instrument.isEmpty()?"Untagged":instrument;
    }
    static String description(Timeline.Take t){
        if(t.name.isEmpty())return t.instrument;
        return t.instrument.isEmpty()||t.name.equalsIgnoreCase(t.instrument)?t.name:t.name+" · "+t.instrument;
    }
}
