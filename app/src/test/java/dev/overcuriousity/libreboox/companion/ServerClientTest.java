package dev.overcuriousity.libreboox.companion;

import org.junit.Test;
import static org.junit.Assert.*;

public class ServerClientTest {
    @Test public void enroll_body_has_exactly_four_fields() throws Exception {
        org.json.JSONObject b=ServerClient.enrollBody("CODE1234","inst","dev","Go103");
        assertEquals(4,b.length());
        assertEquals("CODE1234",b.getString("code"));assertEquals("inst",b.getString("installationId"));
        assertEquals("dev",b.getString("nativeDeviceId"));assertEquals("Go103",b.getString("model"));
    }
    @Test public void paths_use_companion_prefix() {
        String base="https://libreboox.test";
        assertEquals(base+"/api/v1/companion/enroll",ServerClient.url(base,"enroll"));
        assertEquals(base+"/api/v1/companion/endpoints",ServerClient.url(base,"endpoints"));
        assertEquals(base+"/api/v1/companion/revoke",ServerClient.url(base,"revoke"));
        assertEquals(base+"/api/v1/companion/reference",ServerClient.url(base,"reference"));
        assertEquals(base+"/api/v1/companion/probe",ServerClient.url(base,"probe"));
    }
    @Test public void https_still_required() throws Exception {
        for(String call:new String[]{"redeem","endpoints","reference"}){
            try{
                if(call.equals("redeem"))ServerClient.redeem("http://libreboox.test","CODE","inst","dev");
                else if(call.equals("endpoints"))ServerClient.endpoints("http://libreboox.test","t");
                else ServerClient.reference("http://libreboox.test","t");
                fail(call);
            }catch(UserError e){assertEquals(R.string.error_https_required,e.message);}
        }
    }
    @Test public void return_revokes_the_enrollment_best_effort() throws Exception {
        java.util.List<String> calls=new java.util.ArrayList<>();
        ServerClient.revokeEnrollment(null,(b,t)->calls.add(b+" "+t));
        ServerClient.revokeEnrollment(new org.json.JSONObject(),(b,t)->calls.add(b+" "+t));
        assertEquals(0,calls.size());
        org.json.JSONObject p=new org.json.JSONObject().put("serverURL","https://libreboox.test").put("companionToken","tok");
        ServerClient.revokeEnrollment(p,(b,t)->calls.add(b+" "+t));
        assertEquals(java.util.List.of("https://libreboox.test tok"),calls);
        ServerClient.revokeEnrollment(p,(b,t)->{throw new IllegalStateException("offline");});
    }
    @Test public void a_failing_profile_read_never_surfaces() throws Exception {
        java.util.List<String> calls=new java.util.ArrayList<>();
        ServerClient.revokeEnrollmentFrom(()->{throw new java.io.IOException("unreadable state");},(b,t)->calls.add(b));
        ServerClient.revokeEnrollmentFrom(()->{throw new IllegalStateException("corrupt");},(b,t)->calls.add(b));
        org.json.JSONObject p=new org.json.JSONObject().put("serverURL","https://libreboox.test").put("companionToken","tok");
        ServerClient.revokeEnrollmentFrom(()->p,(b,t)->{throw new java.io.UncheckedIOException(new java.io.IOException("offline"));});
        ServerClient.revokeEnrollmentFrom(()->p,(b,t)->calls.add(b));
        assertEquals(java.util.List.of("https://libreboox.test"),calls);
    }
    @Test public void revoke_outcome_is_reported() throws Exception {
        org.json.JSONObject p=new org.json.JSONObject().put("serverURL","https://libreboox.test").put("companionToken","tok");
        assertEquals("sent",ServerClient.revokeEnrollmentFrom(()->p,(b,t)->true));
        assertEquals("failed",ServerClient.revokeEnrollmentFrom(()->p,(b,t)->false));
        assertEquals("failed",ServerClient.revokeEnrollmentFrom(()->p,(b,t)->{throw new IllegalStateException("offline");}));
        assertEquals("failed",ServerClient.revokeEnrollmentFrom(()->{throw new java.io.IOException("unreadable state");},(b,t)->true));
        assertEquals("none",ServerClient.revokeEnrollmentFrom(()->null,(b,t)->true));
        assertEquals("none",ServerClient.revokeEnrollmentFrom(org.json.JSONObject::new,(b,t)->true));
    }
    @Test public void a_401_to_the_tablets_token_means_libreboox_forgot_it() {
        UserError forgot=ServerClient.httpError(401,true);
        assertEquals(R.string.error_server_forgot_tablet,forgot.message);
        assertTrue(ServerClient.forgotten(forgot));
        assertTrue(ServerClient.forgotten(new java.io.IOException("wrapped",forgot)));
        // Without a token (enrollment) a 401 is an ordinary HTTP failure.
        UserError plain=ServerClient.httpError(401,false);
        assertEquals(R.string.error_server_http_status,plain.message);assertEquals(401,plain.args[0]);
        assertFalse(ServerClient.forgotten(plain));
        assertFalse(ServerClient.forgotten(ServerClient.httpError(403,true)));
        assertFalse(ServerClient.forgotten(ServerClient.httpError(500,true)));
        assertFalse(ServerClient.forgotten(null));
    }
    @Test public void unreachable_server_revoke_is_false_not_thrown() {
        assertFalse(ServerClient.revoke("http://libreboox.test","tok"));
    }
    @Test public void revoke_outcome_is_journaled_after_return_and_never_throws() throws Exception {
        org.json.JSONObject p=new org.json.JSONObject().put("serverURL","https://libreboox.test").put("companionToken","tok");
        org.json.JSONObject journal=new org.json.JSONObject().put("phase","restored");
        java.util.List<String> written=new java.util.ArrayList<>();
        TransitionController.revokeAndNote(journal,()->p,(b,t)->false,j->written.add(j.getString("revoke")));
        assertEquals("failed",journal.getString("revoke"));assertEquals(java.util.List.of("failed"),written);
        assertTrue(TransitionController.revokeFailed(journal));
        TransitionController.revokeAndNote(journal,()->p,(b,t)->true,j->{throw new java.io.IOException("disk");});
        assertEquals("sent",journal.getString("revoke"));
        assertFalse(TransitionController.revokeFailed(journal));
        assertFalse(TransitionController.revokeFailed(null));
        assertFalse(TransitionController.revokeFailed(new org.json.JSONObject().put("revoke","none")));
    }
    @Test public void filterParsesListedAndCustom() throws Exception {
        org.json.JSONObject body=new org.json.JSONObject("{\"version\":1,\"listed\":[\"a.example\"],\"custom\":[\"*.b.example\"]}");
        FilterList l=ServerClient.filterList("libreboox.test",new ServerClient.FilterSource(){
            public org.json.JSONObject filter(){return body;}
            public String blocklist(){throw new AssertionError("public list must not be read");}});
        assertEquals(java.util.List.of("a.example"),l.listed());
        assertEquals(java.util.List.of("b.example"),l.custom());
    }
    @Test public void filterFallsBackToPublicListOn404() throws Exception {
        FilterList l=ServerClient.filterList("libreboox.test",new ServerClient.FilterSource(){
            public org.json.JSONObject filter()throws Exception{throw ServerClient.httpError(404,true);}
            public String blocklist(){return "# hosts\nx.example\nlibreboox.test\n";}});
        assertEquals(java.util.List.of("x.example"),l.listed());
        assertEquals(0,l.custom().size());
    }
    @Test public void filterDoesNotFallBackOnOtherFailures() {
        int[] codes={401,403,500};
        for(int code:codes){
            try{
                ServerClient.filterList("libreboox.test",new ServerClient.FilterSource(){
                    public org.json.JSONObject filter()throws Exception{throw ServerClient.httpError(code,true);}
                    public String blocklist(){throw new AssertionError("no fallback on "+code);}});
                fail(""+code);
            }catch(Exception e){assertTrue(e instanceof UserError);}
        }
        try{
            ServerClient.filterList("libreboox.test",new ServerClient.FilterSource(){
                public org.json.JSONObject filter()throws Exception{throw new java.io.IOException("offline");}
                public String blocklist(){throw new AssertionError("no fallback offline");}});
            fail();
        }catch(Exception e){assertTrue(e instanceof java.io.IOException);}
    }
    @Test public void filterPathIsTheCompanionRoute() {
        assertEquals("https://libreboox.test/api/v1/companion/filter",ServerClient.url("https://libreboox.test","filter"));
    }
}
