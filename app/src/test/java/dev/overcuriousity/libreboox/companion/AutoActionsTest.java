package dev.overcuriousity.libreboox.companion;
import java.util.List;import org.json.JSONObject;import org.junit.Test;import static org.junit.Assert.*;
import static dev.overcuriousity.libreboox.companion.AutoActions.Action.*;
public class AutoActionsTest {
 static JSONObject active()throws Exception{
  return new JSONObject().put("available",true).put("phase","active").put("hasBaseline",true)
   .put("identityMatches",true).put("configurationMatches",true).put("allFilesAccess",true)
   .put("flags",new JSONObject().put("notes","true").put("reader","true"));}
 static ConnectionState state(JSONObject s){return new ConnectionState(s);}

 @Test public void resumeBeforeAnythingElse()throws Exception {
  ConnectionState s=state(active().put("phase","enable_requested").put("enrolledClusterSelected",true));
  assertTrue(s.canResume);
  assertEquals(List.of(RESUME_CONNECTION),AutoActions.decide(s,3,false,true));
 }
 @Test public void serverFailureWritesNothing()throws Exception {
  assertEquals(List.of(),AutoActions.decide(state(active()),0,false,false));
 }
 @Test public void endpointUpdateThenSettings()throws Exception {
  assertEquals(List.of(UPDATE_ENDPOINTS,SYNC_SETTINGS),AutoActions.decide(state(active()),2,false,true));
 }
 @Test public void settingsOnlyWhenNothingChanged()throws Exception {
  assertEquals(List.of(SYNC_SETTINGS),AutoActions.decide(state(active()),0,false,true));
 }
 @Test public void nothingWithoutConnection()throws Exception {
  assertEquals(List.of(),AutoActions.decide(state(new JSONObject()),0,false,true));
  assertEquals(List.of(),AutoActions.decide(state(active().put("identityMatches",false)),0,false,true));
 }
 @Test public void nothingWithoutFilesAccess()throws Exception {
  assertEquals(List.of(),AutoActions.decide(state(active().put("allFilesAccess",false)),2,false,true));
 }
 @Test public void settingsOnlyChangeIsTaken()throws Exception {
  // The owner changed the time server in the web app; no cluster endpoint changed.
  assertEquals(List.of(UPDATE_ENDPOINTS,SYNC_SETTINGS),AutoActions.decide(state(active()),0,true,true));
  assertEquals("unreachable: nothing",List.of(),AutoActions.decide(state(active()),0,true,false));
 }
 @Test public void settingsChangedComparesTheProfilesSettings()throws Exception {
  JSONObject stored=new JSONObject().put("settings",new JSONObject().put("ntp",new org.json.JSONArray().put("ptbtime1.ptb.de")).put("captivePortal","https://l.example/generate_204"));
  JSONObject same=new JSONObject().put("settings",new JSONObject().put("captivePortal","https://l.example/generate_204").put("ntp",new org.json.JSONArray().put("ptbtime1.ptb.de")));
  JSONObject other=new JSONObject().put("settings",new JSONObject().put("ntp",new org.json.JSONArray().put("time.example")).put("captivePortal","https://l.example/generate_204"));
  assertFalse(AutoActions.settingsChanged(stored,same));
  assertTrue(AutoActions.settingsChanged(stored,other));
  assertTrue("none stored yet",AutoActions.settingsChanged(new JSONObject(),other));
  assertFalse("a reply without settings changes nothing",AutoActions.settingsChanged(stored,new JSONObject()));
 }
}
