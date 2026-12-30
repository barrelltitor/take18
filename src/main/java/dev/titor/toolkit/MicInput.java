package dev.titor.toolkit;

import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MicrophoneDirection;
import android.os.Build;
import java.io.IOException;
import java.util.*;

import static android.media.AudioDeviceInfo.*;

/** A routable Android input, or a request for the phone's own array to favour one side. */
final class MicInput {
    enum Kind { AUTO, PHONE, BUILT_IN, EXTERNAL, SCREEN, BACK }
    static final MicInput AUTO=new MicInput(Kind.AUTO,-1,"","Auto","Automatic · Android default");
    static final MicInput PHONE=new MicInput(Kind.PHONE,-1,"","Phone","Phone · Default built-in mic");

    final Kind kind;
    final int id;
    final String key,label,title;

    private MicInput(Kind kind,int id,String key,String label,String title){
        this.kind=kind;this.id=id;this.key=key;this.label=label;this.title=title;
    }
    boolean isPhone(){return kind!=Kind.AUTO&&kind!=Kind.EXTERNAL;}
    boolean exact(){return kind==Kind.BUILT_IN||kind==Kind.EXTERNAL;}
    boolean focus(){return kind==Kind.SCREEN||kind==Kind.BACK;}
    boolean matches(MicInput other){
        return kind==other.kind&&(key.isEmpty()?id==other.id:key.equals(other.key));
    }

    // Only public device ports can be selected. Physical capsules in the same
    // array can share a port, and must not be presented as separate switches.
    record Port(int id,int type,String address,String product){
        boolean builtIn(){return type==TYPE_BUILTIN_MIC;}
        String position(){
            return switch(address){
                case "bottom" -> "Bottom";
                case "top" -> "Top";
                case "back","rear" -> "Back";
                case "both" -> "Both mics";
                case "front" -> "Front";
                case "left" -> "Left";
                case "right" -> "Right";
                case "primary" -> "Primary";
                case "secondary" -> "Secondary";
                default -> "";
            };
        }
        String name(){
            return switch(type){
                case TYPE_BUILTIN_MIC -> position().isEmpty()?"Phone":position();
                case TYPE_WIRED_HEADSET -> "Wired headset";
                case TYPE_BLUETOOTH_SCO, TYPE_BLE_HEADSET -> "Bluetooth";
                default -> product.isEmpty()?"External mic":product;
            };
        }
    }
    static Port port(AudioDeviceInfo d){
        boolean internal=d.getType()==TYPE_BUILTIN_MIC;
        String address=internal&&Build.VERSION.SDK_INT>=28?d.getAddress().trim().toLowerCase(Locale.ROOT):"";
        return new Port(d.getId(),d.getType(),address,Objects.toString(d.getProductName(),""));
    }
    static List<MicInput> choices(AudioManager manager){
        List<Port> devices=new ArrayList<>();
        for(AudioDeviceInfo d:manager.getDevices(AudioManager.GET_DEVICES_INPUTS))devices.add(port(d));
        return choices(devices,Build.VERSION.SDK_INT>=29);
    }
    static List<MicInput> choices(List<Port> devices,boolean canFocus){
        List<MicInput> result=new ArrayList<>();
        result.add(AUTO);
        Map<Integer,Port> builtIn=new LinkedHashMap<>();
        for(Port p:devices)if(p.builtIn())builtIn.putIfAbsent(p.id,p);
        if(!builtIn.isEmpty())result.add(PHONE);
        if(builtIn.size()>1){
            int index=0;
            for(Port p:builtIn.values()){
                index++;
                String name=p.position();
                boolean unique=!p.address.isEmpty();
                boolean named=!name.isEmpty();
                for(Port other:builtIn.values())if(other.id!=p.id){
                    if(other.address.equals(p.address))unique=false;
                    if(other.position().equals(name))named=false;
                }
                // Android port IDs may change at boot. Never persist one as an identity.
                String key=unique?"mic-"+Integer.toHexString(p.address.hashCode()):"";
                if(!named)name="Input "+index;
                String suffix=unique?"":" · This session";
                result.add(new MicInput(Kind.BUILT_IN,p.id,key,name,"Phone · "+name+suffix));
            }
        }else if(!builtIn.isEmpty()&&canFocus){
            result.add(new MicInput(Kind.SCREEN,-1,"screen","Screen side","Phone · Prefer screen side"));
            result.add(new MicInput(Kind.BACK,-1,"back","Back side","Phone · Prefer back side"));
        }
        for(Port p:devices){
            switch(p.type){
                case TYPE_WIRED_HEADSET,TYPE_BLUETOOTH_SCO,TYPE_BLE_HEADSET,TYPE_USB_DEVICE,
                     TYPE_USB_HEADSET,TYPE_USB_ACCESSORY,TYPE_LINE_ANALOG,TYPE_LINE_DIGITAL ->
                    result.add(new MicInput(Kind.EXTERNAL,p.id,"",p.name(),p.name()+" · "+p.id));
            }
        }
        return result;
    }

    void save(SharedPreferences prefs){
        prefs.edit().putBoolean("phoneMic",isPhone()).putString("phoneMicChoice",key).apply();
    }
    static MicInput load(AudioManager manager,SharedPreferences prefs){
        if(!prefs.getBoolean("phoneMic",false))return AUTO;
        String key=prefs.getString("phoneMicChoice","");
        return key.isEmpty()?PHONE:restore(choices(manager),key);
    }
    static MicInput restore(List<MicInput> choices,String key){
        if(!key.isEmpty())for(MicInput c:choices)if(c.key.equals(key))return c;
        // A backup may have come from a different phone. Stay on a built-in mic.
        return PHONE;
    }

    int preferredId(List<Port> ports)throws IOException{
        if(kind==Kind.AUTO)return -1;
        if(kind==Kind.BUILT_IN&&!key.isEmpty()){
            // Re-resolve on each start: plugging in a headset can renumber the ports.
            for(MicInput option:choices(ports,false))if(matches(option))return option.id;
            throw new IOException("Selected phone mic unavailable. Choose another input.");
        }
        for(Port p:ports){
            if(isPhone()!=p.builtIn())continue;
            if(!exact())return p.id;
            if(p.id==id)return id;
        }
        throw new IOException("Selected microphone unavailable. Choose another input.");
    }
    MicInput apply(AudioManager manager,AudioRecord mic)throws IOException{
        if(kind==Kind.AUTO)return this;
        AudioDeviceInfo[] inputs=manager.getDevices(AudioManager.GET_DEVICES_INPUTS);
        List<Port> ports=new ArrayList<>();
        for(AudioDeviceInfo d:inputs)ports.add(port(d));
        int requested=preferredId(ports);
        for(AudioDeviceInfo d:inputs)if(d.getId()==requested&&mic.setPreferredDevice(d)){
            return exact()&&requested!=id?new MicInput(kind,requested,key,label,title):this;
        }
        throw new IOException("Android rejected this microphone.");
    }
    boolean requestFocus(AudioRecord mic){
        if(!focus()||Build.VERSION.SDK_INT<29)return false;
        try{
            return mic.setPreferredMicrophoneDirection(kind==Kind.SCREEN?
                MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER:MicrophoneDirection.MIC_DIRECTION_AWAY_FROM_USER);
        }catch(IllegalStateException|UnsupportedOperationException|IllegalArgumentException unavailable){
            return false;
        }
    }
    boolean accepts(int routeId,int type){
        if(kind==Kind.AUTO)return true;
        if(isPhone()!=(type==TYPE_BUILTIN_MIC))return false;
        return !exact()||routeId==id;
    }
    String routeName(Port actual,boolean focusAccepted){
        if(focus())return focusAccepted?(kind==Kind.SCREEN?"Screen preferred":"Back preferred"):"Phone · No focus";
        return exact()?label:actual.name();
    }
    String timingKey(String pair,boolean focusAccepted){
        if(kind!=Kind.BUILT_IN&&!(focus()&&focusAccepted))return pair;
        return Integer.toHexString(Objects.hash(pair,key.isEmpty()?"session-"+id:key));
    }
}
