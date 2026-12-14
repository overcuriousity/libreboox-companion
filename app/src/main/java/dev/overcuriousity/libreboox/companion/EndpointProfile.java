package dev.overcuriousity.libreboox.companion;
import org.json.*;import java.io.IOException;
final class EndpointProfile {
 // libreboox serves every endpoint itself: no field may stay on stock Onyx, and none may name a vendor
 // host. VENDOR lists the Onyx/BOOX hosts from the tablet inventory (2026-12-11), matched as the
 // host itself or any subdomain of it.
 static final java.util.List<String> VENDOR=java.util.List.of("boox.com","send2boox.com","o-in.me","onyx-static.oss-cn-shenzhen.aliyuncs.com","59.41.197.202","119.23.143.188");
 static final String[] HOSTS={"onyxHostBaseUrl","onyxCloudDataHostBaseUrl","onyxLogHostBaseUrl","onyxContentHostBaseUrl","onyxSend2BooxHostBaseUrl","shopBookUrl","onyxMaterialHostBaseUrl","onyxCouchbaseWSSHost","onyxMessageReplicator"};
 private static final java.util.Set<String> WSS=java.util.Set.of("onyxCouchbaseWSSHost","onyxMessageReplicator");
 static boolean vendor(String host){if(host==null)return false;String h=host.toLowerCase(java.util.Locale.ROOT);if(h.endsWith("."))h=h.substring(0,h.length()-1);for(String v:VENDOR)if(h.equals(v)||h.endsWith("."+v))return true;return false;}
 private static void notVendor(String url)throws java.io.IOException {String host;try{host=java.net.URI.create(url.trim()).getHost();}catch(IllegalArgumentException e){throw new UserError(R.string.error_invalid_server_endpoint);}if(vendor(host))throw new UserError(R.string.error_server_points_at_boox);}
 // The enrolled server itself, before any code is sent to it.
 static void requireOwnServer(String base)throws java.io.IOException {notVendor(base);}
 private static void endpoint(String base,String url,String scheme)throws java.io.IOException {notVendor(url);SafeURL.sameOrigin(base,url,scheme);}
 static JSONObject validate(String base,JSONObject p)throws Exception {
  requireOwnServer(base);
  if(p.getInt("version")!=1||p.toString().length()>65536)throw new UserError(R.string.error_unsupported_server_profile);
  if(!p.getString("deviceId").matches("[0-9a-f]{32}"))throw new UserError(R.string.error_unsupported_server_profile);String uid=p.getString("nativeUid");if(!uid.matches("[a-zA-Z0-9_-]{1,80}"))throw new UserError(R.string.error_invalid_native_library_identity);
  JSONObject c=p.getJSONObject("cluster");String id=c.getString("clusterId");if(!id.matches("libreboox_[a-z0-9]{8,32}")||!id.equals(c.getString("lang")))throw new UserError(R.string.error_invalid_custom_cluster_identity);
  JSONObject h=c.getJSONObject("clusterHost");for(String k:HOSTS)endpoint(base,h.getString(k),WSS.contains(k)?"wss":"https");
  // Written into the native entry too: libreboox serves both at wss://<base host>/replicate.
  for(String part:new String[]{"couchbase","messageCouchbase"})endpoint(base,c.getJSONObject(part).getString("onyxCouchbaseWSSHost"),"wss");
  JSONObject o=c.getJSONObject("ossConfig");for(String k:new String[]{"ossNoteEndPoint","ossDeprecatedEndPoint","ossAIEndPoint","ossLogEndpoint","ossTestEndpoint"})endpoint(base,o.getString(k),"https");for(String k:new String[]{"ossNoteBucket","ossDeprecatedBucket","ossAIBucket","ossLogBucket","ossTestBucket"})if(!o.getString(k).matches("[a-z0-9-]{3,63}"))throw new UserError(R.string.error_invalid_native_bucket);
  JSONObject a=p.getJSONObject("account");if(a.getString("account").length()>200||a.getString("code").length()>128||a.getString("code").length()<6||p.getString("companionToken").length()<32)throw new UserError(R.string.error_invalid_enrollment_credentials);JSONObject settings=settings(p.optJSONObject("settings"));JSONArray ntp=settings.getJSONArray("ntp");for(int i=0;i<ntp.length();i++)if(vendor(ntp.getString(i)))throw new UserError(R.string.error_server_points_at_boox);if(!settings.isNull("captivePortal")){if(!settings.getString("captivePortal").startsWith("https://"))throw new UserError(R.string.error_https_required);notVendor(settings.getString("captivePortal"));}p.put("settings",settings);p.put("serverURL",base);return p;
 }
 // The saved profile with the endpoints reply's cluster and settings, validated like an enrollment.
 // The library and cluster identity may never change without a fresh enrollment.
 static JSONObject candidate(JSONObject stored,JSONObject reply)throws Exception {
  if(!stored.getString("nativeUid").equals(reply.getString("nativeUid")))throw new UserError(R.string.error_server_library_identity_differs);
  String id=stored.getJSONObject("cluster").getString("clusterId");JSONObject next=reply.getJSONObject("cluster");
  if(!id.equals(next.getString("clusterId"))||!id.equals(next.getString("lang")))throw new UserError(R.string.error_server_changed_the_cluster_identity_enroll_again);
  return validate(stored.getString("serverURL"),new JSONObject(stored.toString()).put("cluster",next).put("settings",reply.optJSONObject("settings")));
 }
 // Kept with the profile, unused until a later phase. Missing or extra keys are tolerated.
 static JSONObject settings(JSONObject raw)throws JSONException {JSONArray ntp=new JSONArray();Object cp=JSONObject.NULL;if(raw!=null){JSONArray in=raw.optJSONArray("ntp");if(in!=null)for(int i=0;i<in.length();i++){String h=in.optString(i,"");if(!h.isEmpty())ntp.put(h);}String c=raw.isNull("captivePortal")?"":raw.optString("captivePortal","");if(!c.isEmpty())cp=c;}return new JSONObject().put("ntp",ntp).put("captivePortal",cp);}
 static JSONObject marker(JSONObject p)throws JSONException {JSONObject c=p.getJSONObject("cluster");return new JSONObject().put("serverId",c.getString("clusterId")).put("lang",c.getString("lang")).put("name",c.getString("name")).put("region",c.getString("region")).put("host",c.getJSONObject("clusterHost")).put("ossConfig",c.getJSONObject("ossConfig"));}
 // The installed entry with the server's endpoint values; names each changed value in changes.
 static JSONObject updatedEntry(JSONObject entry,JSONObject next,JSONArray changes)throws JSONException {JSONObject updated=new JSONObject(entry.toString());for(String part:new String[]{"clusterHost","ossConfig","couchbase","messageCouchbase"}){JSONObject from=entry.optJSONObject(part),to=next.optJSONObject(part);if(to==null)continue;if(from==null)from=new JSONObject();java.util.Iterator<String> keys=to.keys();while(keys.hasNext()){String k=keys.next();if(!to.getString(k).equals(from.optString(k,null)))changes.put(part+"."+k);}updated.put(part,new JSONObject(to.toString()));}return updated;}
 // The marker with exactly this server's entry replaced; other servers are kept byte-for-byte in value.
 static byte[] replaceMarker(byte[] raw,JSONObject profile)throws Exception {String id=profile.getJSONObject("cluster").getString("clusterId");JSONArray markers=new JSONArray(new String(raw,java.nio.charset.StandardCharsets.UTF_8));int at=-1;for(int i=0;i<markers.length();i++)if(id.equals(markers.getJSONObject(i).optString("serverId"))){if(at>=0)throw new UserError(R.string.error_marker_lists_this_server_twice);at=i;}if(at<0)throw new UserError(R.string.error_marker_no_longer_lists_this_server_inspect);markers.put(at,marker(profile));return markers.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);}
}
