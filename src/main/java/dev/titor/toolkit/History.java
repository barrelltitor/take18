package dev.titor.toolkit;

import java.util.ArrayDeque;
import java.util.function.Consumer;

final class History {
    private static final class Edit {
        final String state;
        final Consumer<Boolean> label;
        Edit(String state,Consumer<Boolean> label){this.state=state;this.label=label;}
    }
    private final ArrayDeque<Edit> past=new ArrayDeque<>(),future=new ArrayDeque<>();
    void change(String old,String next){
        change(old,next,null);
    }
    void change(String old,String next,Consumer<Boolean> label){
        if(old.equals(next))return;
        if(past.size()==40)past.removeFirst();
        past.addLast(new Edit(old,label));
        future.clear();
    }
    boolean available(boolean redo){return !(redo?future:past).isEmpty();}
    String move(String current,boolean redo){
        if(!available(redo))return current;
        Edit edit=(redo?future:past).removeLast();
        (redo?past:future).addLast(new Edit(current,edit.label));
        if(edit.label!=null)edit.label.accept(redo);
        return edit.state;
    }
}
