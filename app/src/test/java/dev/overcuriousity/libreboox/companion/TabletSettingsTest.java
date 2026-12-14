package dev.overcuriousity.libreboox.companion;
import java.util.*;import org.json.*;import org.junit.Test;import static org.junit.Assert.*;
public class TabletSettingsTest {
 static final String CHECK="https://lb.example/generate_204";
 /** A Settings.Global stand-in: a map, counting writes. */
 static final class FakeStore implements TabletSettings.Store {
  final Map<String,String> rows=new HashMap<>();int puts,deletes;boolean denied;final Set<String> ignored=new HashSet<>();
  public String get(String k){return rows.get(k);}
  public void put(String k,String v){if(denied)throw new SecurityException("WRITE_SECURE_SETTINGS");puts++;if(!ignored.contains(k))rows.put(k,v);}
  public void delete(String k){if(denied)throw new SecurityException("WRITE_SECURE_SETTINGS");deletes++;rows.remove(k);}
 }
 static JSONObject settings(String... ntp)throws Exception{return new JSONObject().put("ntp",new JSONArray(Arrays.asList(ntp))).put("captivePortal",CHECK);}
 static JSONObject desired()throws Exception{return TabletSettings.desired(settings("ptbtime1.ptb.de","ptbtime2.ptb.de"));}

 @Test public void desiredUsesProfileValues()throws Exception {
  JSONObject d=desired();
  // Android 15 on the Go 10.3 takes a |-separated list of ntp:// addresses (tablet finding 2026-12-14).
  assertEquals("ntp://ptbtime1.ptb.de|ntp://ptbtime2.ptb.de",d.getString("ntp_server"));
  // BOOX's NetworkStack reads only this JSON setting; every probe, the fallbacks included, goes to libreboox.
  JSONObject check=new JSONObject(d.getString("captive_portal_http_url_config"));
  for(String list:new String[]{"captivePortalHttpUrls","captivePortalHttpsUrls","defaultCaptivePortalFallbackUrls"})
   assertEquals(list,CHECK,check.getJSONArray(list).getString(0));
  assertEquals(3,check.length());
  assertEquals(TabletSettings.KEYS.length,d.length());
 }
 @Test public void ntpWithPortIsAnNtpAddress()throws Exception {
  // A bare host:port is not valid there: Android silently falls back to time.android.com.
  assertEquals("ntp://ntp.example.org:1234",TabletSettings.desired(settings("ntp.example.org:1234")).getString("ntp_server"));
  assertEquals("ntp://ptbtime1.ptb.de",TabletSettings.desired(settings("ptbtime1.ptb.de")).getString("ntp_server"));
 }
 @Test public void quoteEscapesOnlyWhatJsonNeeds()throws Exception {
  assertEquals("\"a/b\\\"c\\\\d\\u0001\"",TabletSettings.quote("a/b\"c\\d\u0001"));
  assertEquals("a/b\"c\\d\u0001",new JSONArray("["+TabletSettings.quote("a/b\"c\\d\u0001")+"]").getString(0));
 }
 @Test public void desiredIsStableText()throws Exception {
  // Read-back compares text: the same profile must give the same value every time.
  assertEquals(desired().getString("captive_portal_http_url_config"),desired().getString("captive_portal_http_url_config"));
  assertEquals("{\"captivePortalHttpUrls\":[\"https://lb.example/generate_204\"],\"captivePortalHttpsUrls\":[\"https://lb.example/generate_204\"],\"defaultCaptivePortalFallbackUrls\":[\"https://lb.example/generate_204\"]}",
   desired().getString("captive_portal_http_url_config"));
 }
 @Test public void snapshotMarksAbsentAndWritesNothing()throws Exception {
  FakeStore s=new FakeStore();s.rows.put("captive_portal_http_url_config","{\"captivePortalHttpUrls\":[\"http://en-ntp.boox.com/generate_204\"]}");
  JSONObject snap=TabletSettings.snapshot(desired(),null,s);
  assertEquals(TabletSettings.ABSENT,snap.getString("ntp_server"));
  assertEquals("{\"captivePortalHttpUrls\":[\"http://en-ntp.boox.com/generate_204\"]}",snap.getString("captive_portal_http_url_config"));
  assertEquals(0,s.puts);assertEquals(0,s.deletes);
 }
 @Test public void secondApplyKeepsFirstSnapshot()throws Exception {
  FakeStore s=new FakeStore();s.rows.put("ntp_server","ntp1.boox.com");
  JSONObject snap1=TabletSettings.snapshot(desired(),null,s);TabletSettings.write(desired(),s);
  JSONObject d2=TabletSettings.desired(settings("time.example"));
  JSONObject snap2=TabletSettings.snapshot(d2,snap1,s);
  for(String k:TabletSettings.KEYS)assertEquals(k,snap1.getString(k),snap2.getString(k));
  assertEquals("ntp1.boox.com",snap2.getString("ntp_server"));
 }
 @Test public void writeChangesOnlyDifferingKeys()throws Exception {
  FakeStore s=new FakeStore();TabletSettings.write(desired(),s);int first=s.puts;
  TabletSettings.write(desired(),s);
  assertEquals(TabletSettings.KEYS.length,first);assertEquals(first,s.puts);
 }
 @Test public void readbackMismatchNamesKey()throws Exception {
  FakeStore s=new FakeStore();s.ignored.add("ntp_server");
  try{TabletSettings.write(desired(),s);fail();}
  catch(UserError e){assertEquals(R.string.error_setting_readback,e.message);assertEquals("ntp_server",e.args[0]);}
 }
 @Test public void restorePutsValuesAndDeletesAbsent()throws Exception {
  FakeStore s=new FakeStore();s.rows.put("ntp_server","ptbtime1.ptb.de");s.rows.put("captive_portal_https_url",CHECK);
  TabletSettings.restore(new JSONObject().put("ntp_server",TabletSettings.ABSENT).put("captive_portal_https_url","x"),s);
  assertFalse(s.rows.containsKey("ntp_server"));assertEquals("x",s.rows.get("captive_portal_https_url"));
 }
 @Test public void restoreWithoutSnapshotTouchesNothing()throws Exception {
  FakeStore s=new FakeStore();s.rows.put("ntp_server","ptbtime1.ptb.de");
  TabletSettings.restore(null,s);
  assertEquals(0,s.puts);assertEquals(0,s.deletes);assertEquals("ptbtime1.ptb.de",s.rows.get("ntp_server"));
 }
 @Test public void applyWithoutPermissionReportsNotApplied()throws Exception {
  FakeStore s=new FakeStore();s.denied=true;
  try{TabletSettings.write(desired(),s);fail();}catch(SecurityException expected){}
  assertEquals(TabletSettings.KEYS.length,TabletSettings.differing(desired(),s).size());
 }
 @Test public void differingListsChangedKeys()throws Exception {
  FakeStore s=new FakeStore();TabletSettings.write(desired(),s);s.rows.put("ntp_server","ntp1.boox.com");
  assertEquals(List.of("ntp_server"),TabletSettings.differing(desired(),s));
 }
 @Test public void noCheckAddressLeavesCaptiveKeysAlone()throws Exception {
  JSONObject d=TabletSettings.desired(new JSONObject().put("ntp",new JSONArray().put("ptbtime1.ptb.de")).put("captivePortal",JSONObject.NULL));
  assertEquals(1,d.length());assertTrue(d.has("ntp_server"));
 }
}
