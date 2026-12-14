package dev.overcuriousity.libreboox.companion;
import org.json.*;import org.junit.Test;import static org.junit.Assert.*;
public class EndpointProfileTest {
 static final String BASE="https://libreboox.test";
 static final String[] HOSTS={"onyxHostBaseUrl","onyxCloudDataHostBaseUrl","onyxLogHostBaseUrl","onyxContentHostBaseUrl","onyxSend2BooxHostBaseUrl","shopBookUrl","onyxMaterialHostBaseUrl","onyxCouchbaseWSSHost","onyxMessageReplicator"};
 // libreboox's golden enrollment profile (crates/libreboox/tests/fixtures/profile.json), with a real-length token.
 static JSONObject profile()throws Exception {
  String raw;try(java.io.InputStream in=EndpointProfileTest.class.getResourceAsStream("/profile.json")){raw=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}
  return new JSONObject(raw).put("companionToken","t".repeat(43));
 }
 static JSONObject profile(String key,String value)throws Exception {JSONObject p=profile();if(key!=null)p.getJSONObject("cluster").getJSONObject("clusterHost").put(key,value);return p;}
 static void rejected(JSONObject p,int error){try{EndpointProfile.validate(BASE,p);fail(p.toString());}catch(UserError e){assertEquals(p.toString(),error,e.message);}catch(Exception e){throw new AssertionError(e);}}

 @Test public void libreboox_profile_validates()throws Exception {
  JSONObject p=EndpointProfile.validate(BASE,profile());
  assertEquals(BASE,p.getString("serverURL"));
  assertEquals("https://libreboox.test/generate_204",p.getJSONObject("settings").getString("captivePortal"));
  assertEquals("[\"ptbtime1.ptb.de\",\"ptbtime2.ptb.de\",\"ptbtime3.ptb.de\"]",p.getJSONObject("settings").getJSONArray("ntp").toString());}
 @Test public void old_quire_cluster_prefix_is_refused()throws Exception {
  JSONObject p=profile();p.getJSONObject("cluster").put("clusterId","quire_0011223344556677").put("lang","quire_0011223344556677");
  rejected(p,R.string.error_invalid_custom_cluster_identity);}
 @Test public void any_boox_host_is_rejected()throws Exception {
  for(String k:HOSTS)rejected(profile(k,"https://en-data.boox.com"),R.string.error_server_points_at_boox);
  for(String k:new String[]{"onyxCouchbaseWSSHost","onyxMessageReplicator"})rejected(profile(k,"wss://cb.boox.com/neocloud"),R.string.error_server_points_at_boox);
  for(String part:new String[]{"couchbase","messageCouchbase"}){JSONObject p=profile();p.getJSONObject("cluster").getJSONObject(part).put("onyxCouchbaseWSSHost","wss://eurcb.boox.com/neocloud");rejected(p,R.string.error_server_points_at_boox);}
  JSONObject oss=profile();oss.getJSONObject("cluster").getJSONObject("ossConfig").put("ossNoteEndPoint","https://en-data.boox.com");rejected(oss,R.string.error_server_points_at_boox);}
 @Test public void other_origin_is_rejected()throws Exception {
  for(String k:HOSTS){boolean wss=k.equals("onyxCouchbaseWSSHost")||k.equals("onyxMessageReplicator");
   for(String v:wss?new String[]{"wss://other.example/replicate","wss://libreboox.test.evil.example/replicate","wss://libreboox.test:8443/replicate","https://libreboox.test/replicate","ws://libreboox.test/replicate"}:new String[]{"https://other.example","https://libreboox.test.evil.example","https://libreboox.test:8443","http://libreboox.test","wss://libreboox.test","https://user@libreboox.test"})
    rejected(profile(k,v),R.string.error_endpoint_is_outside_the_enrolled_server);}
  for(String k:new String[]{"ossNoteEndPoint","ossDeprecatedEndPoint","ossAIEndPoint","ossLogEndpoint","ossTestEndpoint"}){JSONObject p=profile();p.getJSONObject("cluster").getJSONObject("ossConfig").put(k,"https://other.example");rejected(p,R.string.error_endpoint_is_outside_the_enrolled_server);}}
 @Test public void couchbase_must_be_same_origin_wss()throws Exception {
  for(String part:new String[]{"couchbase","messageCouchbase"}){
   for(String v:new String[]{"https://libreboox.test/replicate","ws://libreboox.test/replicate","wss://other.example/replicate","wss://libreboox.test.evil.example/replicate"}){JSONObject p=profile();p.getJSONObject("cluster").getJSONObject(part).put("onyxCouchbaseWSSHost",v);rejected(p,R.string.error_endpoint_is_outside_the_enrolled_server);}
   JSONObject missing=profile();missing.getJSONObject("cluster").remove(part);try{EndpointProfile.validate(BASE,missing);fail(part);}catch(JSONException|java.io.IOException expected){}}}
 @Test public void vendor_hosts_are_a_small_suffix_list()throws Exception {
  for(String h:new String[]{"boox.com","en-data.boox.com","EN-DATA.BOOX.COM","push.boox.com.","send2boox.com","client.send2boox.com","oa.o-in.me","cloud.o-in.me","onyx-static.oss-cn-shenzhen.aliyuncs.com","59.41.197.202","119.23.143.188"})assertTrue(h,EndpointProfile.vendor(h));
  for(String h:new String[]{"libreboox.test","notboox.com","boox.com.evil.example","myboox.home","oss-cn-shenzhen.aliyuncs.com","o-in.me.example","ptbtime1.ptb.de",""})assertFalse(h,EndpointProfile.vendor(h));
  for(String bad:new String[]{"https://send2boox.com","https://cloud.o-in.me","https://en-data.boox.com"})rejected(profile("onyxHostBaseUrl",bad),R.string.error_server_points_at_boox);}
 @Test public void a_vendor_server_address_is_rejected()throws Exception {
  for(String base:new String[]{"https://boox.com","https://en-data.boox.com","https://send2boox.com","https://oa.o-in.me"}){
   try{EndpointProfile.requireOwnServer(base);fail(base);}catch(UserError e){assertEquals(R.string.error_server_points_at_boox,e.message);}
   JSONObject p=new JSONObject(profile().toString().replace("libreboox.test",base.substring(8)));
   try{EndpointProfile.validate(base,p);fail(base);}catch(UserError e){assertEquals(R.string.error_server_points_at_boox,e.message);}}
  EndpointProfile.requireOwnServer(BASE);}
 @Test public void settings_never_point_at_boox()throws Exception {
  JSONObject ntp=profile();ntp.getJSONObject("settings").put("ntp",new JSONArray().put("ptbtime1.ptb.de").put("ntp1.boox.com"));rejected(ntp,R.string.error_server_points_at_boox);
  JSONObject portal=profile();portal.getJSONObject("settings").put("captivePortal","https://en-data.boox.com/generate_204");rejected(portal,R.string.error_server_points_at_boox);
  // The captive portal may live elsewhere (owner's choice); only vendor hosts are refused.
  JSONObject other=profile();other.getJSONObject("settings").put("captivePortal","https://connectivity.example/generate_204");EndpointProfile.validate(BASE,other);}
 @Test public void settingsAreLenient()throws Exception {
  JSONObject bare=profile();bare.remove("settings");JSONObject none=EndpointProfile.validate(BASE,bare);assertEquals(0,none.getJSONObject("settings").getJSONArray("ntp").length());assertTrue(none.getJSONObject("settings").isNull("captivePortal"));
  JSONObject extra=profile().put("settings",new JSONObject().put("ntp",new JSONArray().put("a.example")).put("captivePortal",JSONObject.NULL).put("future",1));
  JSONObject p=EndpointProfile.validate(BASE,extra);assertEquals("a.example",p.getJSONObject("settings").getJSONArray("ntp").getString(0));assertTrue(p.getJSONObject("settings").isNull("captivePortal"));}
 @Test public void endpoint_reply_refreshes_settings_and_keeps_identity()throws Exception {
  JSONObject stored=EndpointProfile.validate(BASE,profile());JSONObject reply=new JSONObject().put("version",1).put("nativeUid",stored.getString("nativeUid")).put("cluster",new JSONObject(profile().getJSONObject("cluster").toString())).put("settings",new JSONObject().put("ntp",new JSONArray().put("ntp.example")).put("captivePortal",JSONObject.NULL));
  reply.getJSONObject("cluster").getJSONObject("clusterHost").put("shopBookUrl",BASE+"/sink/shop2");
  JSONObject c=EndpointProfile.candidate(stored,reply);
  assertEquals("[\"ntp.example\"]",c.getJSONObject("settings").getJSONArray("ntp").toString());assertTrue(c.getJSONObject("settings").isNull("captivePortal"));
  assertEquals(BASE+"/sink/shop2",c.getJSONObject("cluster").getJSONObject("clusterHost").getString("shopBookUrl"));
  assertEquals(stored.getString("companionToken"),c.getString("companionToken"));assertEquals(BASE,c.getString("serverURL"));
  assertEquals("https://libreboox.test/generate_204",stored.getJSONObject("settings").getString("captivePortal"));
  JSONObject noSettings=new JSONObject(reply.toString());noSettings.remove("settings");assertEquals(0,EndpointProfile.candidate(stored,noSettings).getJSONObject("settings").getJSONArray("ntp").length());
  try{EndpointProfile.candidate(stored,new JSONObject(reply.toString()).put("nativeUid","q_ffffffffffffffffffffffffffffffff"));fail();}catch(UserError e){assertEquals(R.string.error_server_library_identity_differs,e.message);}
  JSONObject moved=new JSONObject(reply.toString());moved.getJSONObject("cluster").put("clusterId","libreboox_ffffffffffffffff").put("lang","libreboox_ffffffffffffffff");
  try{EndpointProfile.candidate(stored,moved);fail();}catch(UserError e){assertEquals(R.string.error_server_changed_the_cluster_identity_enroll_again,e.message);}
  JSONObject boox=new JSONObject(reply.toString());boox.getJSONObject("cluster").getJSONObject("clusterHost").put("onyxCloudDataHostBaseUrl","https://en-data.boox.com");
  try{EndpointProfile.candidate(stored,boox);fail();}catch(UserError e){assertEquals(R.string.error_server_points_at_boox,e.message);}}
 @Test public void updatedEntryChangesOnlyEndpointValues()throws Exception {JSONObject p=profile();JSONObject entry=new JSONObject(p.getJSONObject("cluster").toString()).put("extra","kept");JSONObject next=new JSONObject(p.getJSONObject("cluster").toString());next.getJSONObject("clusterHost").put("onyxCloudDataHostBaseUrl",BASE+"/sink/data2");JSONArray changes=new JSONArray();JSONObject u=EndpointProfile.updatedEntry(entry,next,changes);assertEquals("[\"clusterHost.onyxCloudDataHostBaseUrl\"]",changes.toString());assertEquals("kept",u.getString("extra"));assertEquals(BASE+"/sink/data2",u.getJSONObject("clusterHost").getString("onyxCloudDataHostBaseUrl"));assertEquals(BASE+"/sink/data",entry.getJSONObject("clusterHost").getString("onyxCloudDataHostBaseUrl"));JSONArray none=new JSONArray();EndpointProfile.updatedEntry(u,next,none);assertEquals(0,none.length());}
 @Test public void replaceMarkerTouchesOnlyThisServer()throws Exception {JSONObject p=profile();JSONObject other=new JSONObject().put("serverId","someone_else").put("host",new JSONObject().put("onyxHostBaseUrl","https://other.example"));JSONArray m=new JSONArray().put(other).put(EndpointProfile.marker(p));p.getJSONObject("cluster").getJSONObject("clusterHost").put("shopBookUrl",BASE+"/sink/shop2");JSONArray out=new JSONArray(new String(EndpointProfile.replaceMarker(m.toString().getBytes("UTF-8"),p),"UTF-8"));assertEquals(2,out.length());assertEquals(other.toString(),out.getJSONObject(0).toString());assertEquals(BASE+"/sink/shop2",out.getJSONObject(1).getJSONObject("host").getString("shopBookUrl"));
  for(JSONArray bad:new JSONArray[]{new JSONArray().put(other),new JSONArray().put(EndpointProfile.marker(p)).put(EndpointProfile.marker(p))}){try{EndpointProfile.replaceMarker(bad.toString().getBytes("UTF-8"),p);fail(bad.toString());}catch(java.io.IOException expected){}}}
 @Test public void http_captive_portal_is_refused()throws Exception {
  JSONObject p=profile();p.getJSONObject("settings").put("captivePortal","http://libreboox.test/generate_204");
  rejected(p,R.string.error_https_required);}
}
