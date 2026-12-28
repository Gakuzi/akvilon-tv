package ru.gosha.akvilontv;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.util.Arrays;

/** Explicit local destination for a one-use QR import. Never infer a slot from incoming provider data. */
final class PairingDestination {
    enum Slot {
        BASE("base","Основное подключение"), CAMERA1("camera1","Камера 1"), CAMERA2("camera2","Камера 2"),
        CAMERA3("camera3","Камера 3"), CAMERA4("camera4","Камера 4");
        final String id,label;
        Slot(String id,String label){this.id=id;this.label=label;}
        static Slot require(String id){
            for(Slot slot:values())if(slot.id.equals(id))return slot;
            throw new IllegalArgumentException("Unknown pairing destination");
        }
    }
    enum Result {SAVED, INVALID_PROFILE, NOT_CONFIRMED, ALREADY_USED, BLOCKED, FAILED}
    /** Implementation must write exactly slot, never pivot active profile or substitute another slot.
     * It must atomically recheck writer permissions/session state, ownership and replacement policy.
     * No supplied raw string, profile or identifiers may enter logs, Intent, network or plaintext storage.
     */
    interface Vault {
        Result saveConfirmed(Slot slot,CleverProfile parsed);
    }
    private final Slot slot;
    private boolean consumed;
    PairingDestination(String selectedSlot){slot=Slot.require(selectedSlot);}
    Slot slot(){return slot;}
    String confirmationLabel(){return slot.label;}
    /** Consumes this destination transaction even on failure. Only call from local Save action
     * after the user compares the phone code with the TV. Caller transfers ownership of raw bytes. */
    synchronized Result commit(boolean explicitlyConfirmed,byte[] raw,Vault vault){
        try{
            if(consumed)return Result.ALREADY_USED;
            consumed=true;
            if(!explicitlyConfirmed)return Result.NOT_CONFIRMED;
            if(raw==null||raw.length<1||raw.length>32768)return Result.INVALID_PROFILE;
            if(vault==null)return Result.FAILED;
            CleverProfile parsed;
            try{
                String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
                // Reject control characters other than ordinary whitespace allowed by parser.
                for(int i=0;i<text.length();i++){
                    char c=text.charAt(i);
                    if((c<32&&c!='\t'&&c!='\r'&&c!='\n')||c==127)return Result.INVALID_PROFILE;
                }
                parsed=CleverProfile.parse(text);
            }catch(Exception e){return Result.INVALID_PROFILE;}
            try{
                Result result=vault.saveConfirmed(slot,parsed);
                return result==Result.SAVED||result==Result.BLOCKED||result==Result.FAILED?result:Result.FAILED;
            }catch(Exception e){return Result.FAILED;}
        }finally{if(raw!=null)Arrays.fill(raw,(byte)0);}
    }
    synchronized void cancel(){consumed=true;}
}
