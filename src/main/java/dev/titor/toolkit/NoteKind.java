package dev.titor.toolkit;

enum NoteKind {
    NOTE(0,"Note","Write an idea…"),
    LYRICS(1,"Lyrics","Write your lyrics…"),
    CHORDS_TAB(2,"Chords/Tab","Write chords or paste tab…");

    final int id;
    final String label,hint;

    NoteKind(int id,String label,String hint){
        this.id=id;this.label=label;this.hint=hint;
    }

    // Both the songbook and .mtmix files used 3 for Riff. Keep writing
    // the original Chords ID so older versions can open new tabs too.
    static NoteKind fromId(int id){
        if(id==3)return CHORDS_TAB;
        for(NoteKind kind:values())if(kind.id==id)return kind;
        return null;
    }

    String searchTerms(){
        return this==CHORDS_TAB?label+" tabs riff":label;
    }
}
