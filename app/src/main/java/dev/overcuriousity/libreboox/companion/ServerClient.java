package dev.overcuriousity.libreboox.companion;
import org.json.*;import java.io.*;import java.net.*;import java.nio.charset.StandardCharsets;
final class ServerClient {
 // Bounded error-body prefix without InputStream.readNBytes (Android 13+).
 static byte[] readPrefix(InputStream in,int limit)throws IOException {
  if(limit<0)throw new IllegalArgumentException("negative limit");
  ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[Math.min(4096,limit)];
  while(out.size()<limit){int n=in.read(buffer,0,Math.min(buffer.length,limit-out.size()));if(n<0)break;
   if(n==0){int value=in.read();if(value<0)break;out.write(value);}else out.write(buffer,0,n);}
  return out.toByteArray();
 }
 static String url(String base,String route){return base+"/api/v1/companion/"+route;}
 static JSONObject redeem(String base,String code,String installation,String nativeDevice)throws Exception {return request(url(base,"enroll"),"POST",enrollBody(code,installation,nativeDevice,android.os.Build.MODEL),null);}
 static JSONObject enrollBody(String code,String installation,String nativeDevice,String model)throws JSONException {return new JSONObject().put("code",code).put("installationId",installation).put("nativeDeviceId",nativeDevice).put("model",model);}
 static JSONObject endpoints(String base,String token)throws Exception {return request(url(base,"endpoints"),"GET",null,token);}
 // What to measure, and the measurement (answered with libreboox's judged rows).
 static JSONObject reference(String base,String token)throws Exception {return request(url(base,"reference"),"GET",null,token);}
 static JSONObject probe(String base,String token,JSONObject report)throws Exception {return request(url(base,"probe"),"POST",report,token);}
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
 // After Return: tell the enrolled server to forget this device. Never fails the Return.
 interface ProfileSource { JSONObject read() throws Exception; }
 static String revokeEnrollment(JSONObject profile,Revoker revoker){return revokeEnrollmentFrom(()->profile,revoker);}
 /** Best effort: nothing in reading the profile or revoking may surface after the Return finished.
  *  Returns "sent", "failed" (the server may still hold a live credential) or "none" (nothing enrolled). */
 static String revokeEnrollmentFrom(ProfileSource source,Revoker revoker){try{JSONObject profile=source.read();if(profile==null)return "none";String base=profile.optString("serverURL"),token=profile.optString("companionToken");if(base.isEmpty()||token.isEmpty())return "none";return revoker.revoke(base,token)?"sent":"failed";}catch(Exception ignored){return "failed";}}
 static JSONObject request(String url,String method,JSONObject body,String token)throws Exception {return request(url,method,body,token,262144);}
 /** libreboox's block list (GET /blocklist.txt, public): one host per line with # comments. */
 static String blocklist(String base)throws Exception {return new String(fetch(base+"/blocklist.txt","GET",null,null,65536),StandardCharsets.UTF_8);}
 static JSONObject request(String url,String method,JSONObject body,String token,int limit)throws Exception {byte[] raw=fetch(url,method,body,token,limit);return raw.length==0?new JSONObject():new JSONObject(new String(raw,StandardCharsets.UTF_8));}
 private static byte[] fetch(String url,String method,JSONObject body,String token,int limit)throws Exception {HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();if(!"https".equals(c.getURL().getProtocol()))throw new UserError(R.string.error_https_required);c.setConnectTimeout(15000);c.setReadTimeout(15000);c.setInstanceFollowRedirects(false);c.setRequestMethod(method);if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept-Language",java.util.Locale.getDefault().toLanguageTag());try{if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}}int status=c.getResponseCode();if(status<200||status>=300)throw httpError(status,token!=null);try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>limit)throw new UserError(R.string.error_server_reply_exceeds_limit);out.write(b,0,n);}return out.toByteArray();}}finally{c.disconnect();}}
}
