package dev.overcuriousity.libreboox.companion;
import org.json.*;import java.io.*;import java.net.*;import java.nio.charset.StandardCharsets;
final class ServerClient {
 static String url(String base,String route){return base+"/api/v1/companion/"+route;}
 static JSONObject redeem(String base,String code,String installation,String nativeDevice)throws Exception {return request(url(base,"enroll"),"POST",enrollBody(code,installation,nativeDevice,android.os.Build.MODEL),null);}
 static JSONObject enrollBody(String code,String installation,String nativeDevice,String model)throws JSONException {return new JSONObject().put("code",code).put("installationId",installation).put("nativeDeviceId",nativeDevice).put("model",model);}
 static JSONObject endpoints(String base,String token)throws Exception {return request(url(base,"endpoints"),"GET",null,token);}
 // What to measure, and the measurement (answered with libreboox's judged rows).
 static JSONObject reference(String base,String token)throws Exception {return request(url(base,"reference"),"GET",null,token);}
 // A probe answer carries one judged line per host (up to ConnectionProbe.MAX_HOSTS, about 300 bytes each): 1 MiB.
 static JSONObject probe(String base,String token,JSONObject report)throws Exception {return request(url(base,"probe"),"POST",report,token,1048576);}
 /** What the DNS filter blocks: {"version":1,"listed":[...],"custom":[...]}; older servers answer 404. */
 static JSONObject filter(String base,String token)throws Exception {return request(url(base,"filter"),"GET",null,token,1048576);}
 interface FilterSource { JSONObject filter() throws Exception; String blocklist() throws Exception; }
 /** The filter list; only an HTTP 404 (older libreboox without the route) falls back to the public block list, without custom entries. */
 static FilterList filterList(String base,String token,String serverHost)throws Exception {return filterList(serverHost,new FilterSource(){public JSONObject filter()throws Exception{return ServerClient.filter(base,token);}public String blocklist()throws Exception{return ServerClient.blocklist(base);}});}
 static FilterList filterList(String serverHost,FilterSource source)throws Exception {
  JSONObject body;
  try{body=source.filter();}
  catch(UserError e){if(e.message==R.string.error_server_http_status&&e.args.length>0&&Integer.valueOf(404).equals(e.args[0]))return FilterList.fromPublicList(source.blocklist(),serverHost);throw e;}
  return FilterList.fromServer(body,serverHost);
 }
 // The notes app's counts only (NoteCount.body); libreboox answers 204.
 static void notes(String base,String token,JSONObject count)throws Exception {request(url(base,"notes"),"POST",count,token);}
 // Best effort: the server forgets this device; a failure here must not block going back.
 // A 401 means libreboox already forgot this tablet (removed on its Devices page): that is the goal.
 static boolean revoke(String base,String token){try{request(url(base,"revoke"),"POST",null,token);return true;}catch(Exception e){return forgotten(e);}}
 /** An authenticated call answered 401: libreboox no longer holds this tablet's enrollment. Only
  *  the companion token is ever sent, so a 401 to it means the tablet was removed on libreboox. */
 static UserError httpError(int status,boolean authenticated){return status==401&&authenticated?new UserError(R.string.error_server_forgot_tablet):new UserError(R.string.error_server_http_status,status);}
 /** Whether a failure (or one of its causes) is libreboox's 401 to this tablet's token. */
 static boolean forgotten(Throwable e){for(int depth=0;e!=null&&depth<32;depth++,e=e.getCause())if(e instanceof UserError&&((UserError)e).message==R.string.error_server_forgot_tablet)return true;return false;}
 interface Revoker { boolean revoke(String base,String token); }
 // After Unenroll: tell the enrolled server to forget this device. Never fails the Unenroll.
 interface ProfileSource { JSONObject read() throws Exception; }
 static String revokeEnrollment(JSONObject profile,Revoker revoker){return revokeEnrollmentFrom(()->profile,revoker);}
 /** Best effort: nothing in reading the profile or revoking may surface after the Unenroll finished.
  *  Returns "sent", "failed" (the server may still hold a live credential) or "none" (nothing enrolled). */
 static String revokeEnrollmentFrom(ProfileSource source,Revoker revoker){try{JSONObject profile=source.read();if(profile==null)return "none";String base=profile.optString("serverURL"),token=profile.optString("companionToken");if(base.isEmpty()||token.isEmpty())return "none";return revoker.revoke(base,token)?"sent":"failed";}catch(Exception ignored){return "failed";}}
 static JSONObject request(String url,String method,JSONObject body,String token)throws Exception {return request(url,method,body,token,262144);}
 /** libreboox's block list (GET /blocklist.txt, public): one host per line with # comments. */
 static String blocklist(String base)throws Exception {return new String(fetch(base+"/blocklist.txt","GET",null,null,65536),StandardCharsets.UTF_8);}
 static JSONObject request(String url,String method,JSONObject body,String token,int limit)throws Exception {byte[] raw=fetch(url,method,body,token,limit);return raw.length==0?new JSONObject():new JSONObject(new String(raw,StandardCharsets.UTF_8));}
 private static byte[] fetch(String url,String method,JSONObject body,String token,int limit)throws Exception {HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();if(!"https".equals(c.getURL().getProtocol()))throw new UserError(R.string.error_https_required);c.setConnectTimeout(15000);c.setReadTimeout(15000);c.setInstanceFollowRedirects(false);c.setRequestMethod(method);if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);try{if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}}int status=c.getResponseCode();if(status<200||status>=300)throw httpError(status,token!=null);try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>limit)throw new UserError(R.string.error_server_reply_exceeds_limit);out.write(b,0,n);}return out.toByteArray();}}finally{c.disconnect();}}
}
