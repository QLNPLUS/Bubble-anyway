package com.bubbleanyway.config;

import dev.sightplane.configui.EditorSession;
import dev.sightplane.ui.config.ClientConfigSource;
import dev.sightplane.ui.config.UiConfig;
import java.nio.file.*;
import java.util.*;

public final class ClientConfigEditorCheck {
    static int checks;
    static void check(boolean b, String id) {
        if (!b) throw new AssertionError(id);
        checks++;
    }
    static EditorSession open(UiConfig<?> store) throws Exception {
        for(int i=0;i<30;i++) {
            store.poll();
            var view=store.editorSnapshot();
            if(view.isPresent()) return new EditorSession(store,view.get());
            Thread.sleep(40);
        }
        throw new AssertionError(store.status());
    }
    public static void main(String[] args) throws Exception {
        // A fresh project-local test directory; never edit a live client file.
        Path dir=Files.createTempDirectory(Path.of(args[0]),"editor-check-");
        Path target=dir.resolve("client.toml");
        String source=Files.readString(Path.of(args[1]))+"\n[opaque]\nsentinel = \"keep exactly\"  # preserved\n";
        Files.writeString(target,source);
        var store=(UiConfig<?>)NativeBubbleConfigEditor.create(target);
        var draft=open(store);
        check(draft.keys().size()==14,"native field count");
        check(draft.value("text.lineGap").equals("3"),"migrates default without save");
        check(Files.readString(target).equals(source),"open does not rewrite an existing TOML");
        draft.stage("text.lineGap","6"); draft.stage("toast.recipe.enabled","false");
        check(draft.valid()&&draft.dirty()&&Files.readString(target).equals(source),"draft is local");
        draft=open(store);
        check(draft.value("text.lineGap").equals("3")&&!draft.dirty(),"cancel drops changes");
        draft.stage("text.lineGap","13"); check(!draft.valid(),"reject overflow");
        draft.stage("text.lineGap","3.5"); check(!draft.valid(),"reject fractional gap");
        draft.stage("text.lineGap","6");draft.stage("toast.recipe.theme","bad id!");
        check(!draft.valid(),"reject malformed theme");
        draft.stage("toast.recipe.theme","test:custom/recipe");
        draft.stage("toast.fallback","IGNORE");draft.stage("toast.recipe.enabled","false");
        check(draft.valid()&&draft.apply().accepted(),"apply valid batch");
        check(Files.readString(target).contains("sentinel = \"keep exactly\"  # preserved"),"preserve unknowns and comments");
        var again=(UiConfig<?>)NativeBubbleConfigEditor.create(target);
        var cold=open(again);
        check(cold.value("text.lineGap").equals("6")&&cold.value("toast.recipe.theme").equals("test:custom/recipe")&&cold.value("toast.recipe.enabled").equals("false"),"cold persistence");
        cold.stage("text.lineGap","4");
        var external=Files.readString(target).replace("keep exactly","changed here");
        Files.writeString(target,external);
        check(cold.apply().code()==UiConfig.Code.CONFLICT,"reject concurrent same-size change");
        check(Files.readString(target).equals(external),"no external overwrite");
        var reset=open(again);reset.reset("text.lineGap");check(reset.apply().accepted(),"reset");
        check(open(again).value("text.lineGap").equals("3"),"default restored");
        for(String v:List.of("0","12")){var endpoints=open(again);endpoints.stage("text.lineGap",v);check(endpoints.valid()&&endpoints.apply().accepted(),"endpoint "+v);}
        var escaped=open(again);escaped.stage("toast.recipe.theme","hi\"\n[foreign]");check(!escaped.valid(),"theme cannot inject TOML");
        check(NativeBubbleConfigEditor.get("text.lineGap",()->11)==11,"native fallback with no editor");
        NativeBubbleConfigEditor.registerAt(target);
        NativeBubbleConfigEditor.tick();
        check(NativeBubbleConfigEditor.get("text.lineGap",()->11)==12,"snapshot overrides a disabled native watcher");
        var entries=dev.sightplane.ui.config.UiConfigRegistry.entries();
        var entry=entries.stream().filter(e->e.id().equals("bubble_anyway_client")).findFirst().orElseThrow();
        var live=open((UiConfig<?>)entry.store().get());live.stage("text.lineGap","1");check(live.apply().accepted(),"registered source real apply");
        NativeBubbleConfigEditor.tick();check(NativeBubbleConfigEditor.get("text.lineGap",()->11)==1,"next-tick runtime apply without launcher notification");
        System.out.println("PASS "+checks+" actual editor checks; fields "+draft.keys());
    }
}
