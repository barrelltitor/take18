package dev.titor.toolkit;

import java.util.ArrayDeque;

final class History {
    private final ArrayDeque<String> past=new ArrayDeque<>(),future=new ArrayDeque<>();
    void change(String old,String next){
        if(old.equals(next))return;
        if(past.size()==40)past.removeFirst();
        past.addLast(old);
        future.clear();
    }
    boolean available(boolean redo){return !(redo?future:past).isEmpty();}
    String move(String current,boolean redo){
        if(!available(redo))return current;
        (redo?past:future).addLast(current);
        return (redo?future:past).removeLast();
    }
}
