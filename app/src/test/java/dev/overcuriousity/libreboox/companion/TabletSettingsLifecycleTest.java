package dev.overcuriousity.libreboox.companion;
import java.util.*;import org.json.*;import org.junit.Test;import static org.junit.Assert.*;
public class TabletSettingsLifecycleTest {
 static final class Holder implements TransitionController.Snapshots {
  JSONObject value;boolean failWrite;
  public JSONObject read(){return value;}
  public void write(JSONObject v)throws Exception{if(failWrite)throw new java.io.IOException("disk");value=v;}
  public void clear(){value=null;}
 }
 /** Remembers the snapshot it saw when the first setting was written. */
 static final class WatchingStore implements TabletSettings.Store {
  final Map<String,String> rows=new HashMap<>();final Holder holder;JSONObject seenAtFirstPut;boolean failPut;
  WatchingStore(Holder h){holder=h;}
  public String get(String k){return rows.get(k);}
  public void put(String k,String v)throws Exception{if(failPut)throw new java.io.IOException("write");if(seenAtFirstPut==null)seenAtFirstPut=holder.value==null?new JSONObject():holder.value;rows.put(k,v);}
  public void delete(String k){rows.remove(k);}
 }
 static JSONObject settings()throws Exception{return new JSONObject().put("ntp",new JSONArray().put("ptbtime1.ptb.de")).put("captivePortal","https://lb.example/generate_204");}

 @Test public void snapshotPersistedBeforeFirstWrite()throws Exception {
  Holder h=new Holder();WatchingStore s=new WatchingStore(h);s.rows.put("ntp_server","ntp1.boox.com");
  TransitionController.applySettings(settings(),h,s);
  assertEquals("ntp1.boox.com",s.seenAtFirstPut.getString("ntp_server"));
  assertEquals("ntp://ptbtime1.ptb.de",s.rows.get("ntp_server"));
 }
 @Test public void snapshotWriteFailureWritesNoSetting()throws Exception {
  Holder h=new Holder();h.failWrite=true;WatchingStore s=new WatchingStore(h);s.rows.put("ntp_server","ntp1.boox.com");
  try{TransitionController.applySettings(settings(),h,s);fail();}catch(java.io.IOException expected){}
  assertNull(s.seenAtFirstPut);assertEquals("ntp1.boox.com",s.rows.get("ntp_server"));
 }
 @Test public void restoreRunsWithoutNetwork()throws Exception {
  // restoreSettings takes only the snapshot holder and the store: nothing to reach a server with.
  Holder h=new Holder();WatchingStore s=new WatchingStore(h);s.rows.put("ntp_server","ntp1.boox.com");
  TransitionController.applySettings(settings(),h,s);
  TransitionController.restoreSettings(h,s);
  assertEquals("ntp1.boox.com",s.rows.get("ntp_server"));
  assertFalse(s.rows.containsKey("captive_portal_http_url_config"));
 }
 @Test public void restoreClearsSnapshotAfterSuccess()throws Exception {
  Holder h=new Holder();WatchingStore s=new WatchingStore(h);
  TransitionController.applySettings(settings(),h,s);assertNotNull(h.value);
  TransitionController.restoreSettings(h,s);assertNull(h.value);
 }
 @Test public void failedRestoreKeepsSnapshot()throws Exception {
  Holder h=new Holder();WatchingStore s=new WatchingStore(h);s.rows.put("ntp_server","ntp1.boox.com");
  TransitionController.applySettings(settings(),h,s);s.failPut=true;
  try{TransitionController.restoreSettings(h,s);fail();}catch(java.io.IOException expected){}
  assertNotNull(h.value);assertEquals("ntp1.boox.com",h.value.getString("ntp_server"));
 }
 /** A restore that failed at Unenroll is retried by the next Unenroll, from the kept snapshot. */
 @Test public void failedRestoreIsRetried()throws Exception {
  Holder h=new Holder();WatchingStore s=new WatchingStore(h);s.rows.put("ntp_server","ntp1.boox.com");
  TransitionController.applySettings(settings(),h,s);
  JSONObject journal=new JSONObject().put("phase","restored").put("settingsRestore","failed");
  s.failPut=true;
  assertFalse(TransitionController.retrySettingsRestore(journal,h,s));
  assertEquals("failed",journal.optString("settingsRestore"));
  assertNotNull("the snapshot stays for the next try",h.value);
  s.failPut=false;
  assertTrue(TransitionController.retrySettingsRestore(journal,h,s));
  assertFalse(journal.has("settingsRestore"));
  assertEquals("ntp1.boox.com",s.rows.get("ntp_server"));
  assertNull(h.value);
  // Nothing failed: nothing to retry, nothing touched.
  assertFalse(TransitionController.retrySettingsRestore(new JSONObject().put("phase","restored"),h,s));
 }
}
