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
  assertEquals(List.of(RESUME_CONNECTION),AutoActions.decide(s,3,true));
 }
 @Test public void serverFailureWritesNothing()throws Exception {
  assertEquals(List.of(),AutoActions.decide(state(active()),0,false));
 }
 @Test public void endpointUpdateThenSettings()throws Exception {
  assertEquals(List.of(UPDATE_ENDPOINTS,SYNC_SETTINGS),AutoActions.decide(state(active()),2,true));
 }
 @Test public void settingsOnlyWhenNothingChanged()throws Exception {
  assertEquals(List.of(SYNC_SETTINGS),AutoActions.decide(state(active()),0,true));
 }
 @Test public void nothingWithoutConnection()throws Exception {
  assertEquals(List.of(),AutoActions.decide(state(new JSONObject()),0,true));
  assertEquals(List.of(),AutoActions.decide(state(active().put("identityMatches",false)),0,true));
 }
 @Test public void nothingWithoutFilesAccess()throws Exception {
  assertEquals(List.of(),AutoActions.decide(state(active().put("allFilesAccess",false)),2,true));
 }
}
