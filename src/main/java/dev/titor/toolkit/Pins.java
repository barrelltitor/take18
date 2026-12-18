package dev.titor.toolkit;

import java.util.*;

final class Pins {
    static final int LIMIT=4, COUNT=10;
    private final List<Integer> items=new ArrayList<>();
    boolean labels=true;

    Pins(String encoded,boolean labels){
        this.labels=labels;
        for(String value:encoded.split(",")){
            try{
                int id=Integer.parseInt(value);
                if(id>=0&&id<COUNT&&!items.contains(id))items.add(id);
            }catch(NumberFormatException ignored){}
            if(size()==LIMIT)break;
        }
        if(items.isEmpty())reset();
    }
    void reset(){items.clear();Collections.addAll(items,0,1,2,3);labels=true;}
    int size(){return items.size();}
    int get(int index){return items.get(index);}
    boolean has(int id){return items.contains(id);}
    String encode(){
        StringJoiner joined=new StringJoiner(",");
        for(int id:items)joined.add(String.valueOf(id));
        return joined.toString();
    }
    void put(int slot,int id){
        if(slot<0||slot>=LIMIT||slot>size()||id<0||id>=COUNT)return;
        int previous=items.indexOf(id);
        if(slot==size()){
            if(previous<0)items.add(id);
        }else if(previous>=0)Collections.swap(items,slot,previous);
        else items.set(slot,id);
    }
    void remove(int slot){if(size()>1&&slot>=0&&slot<size())items.remove(slot);}
    List<Integer> others(){
        List<Integer> list=new ArrayList<>();
        for(int id:new int[]{5,4,6,0,1,2,3,7,8,9})if(!has(id))list.add(id);
        return list;
    }
}
