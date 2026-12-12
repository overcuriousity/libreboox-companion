package dev.overcuriousity.libreboox.companion;
import java.net.URI;import java.io.IOException;
final class SafeURL {
 static String base(String text)throws IOException {try {URI u=URI.create(text.trim());if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||!(u.getPath().isEmpty()||"/".equals(u.getPath()))||u.getPort()==0||u.getPort() < -1||u.getPort()>65535)throw new UserError(R.string.error_use_an_https_server_address_without_a);return origin(u);}catch(IllegalArgumentException e){throw new UserError(R.string.error_invalid_https_server_address);}}
 // libreboox's own origin form (Url::origin): lower-case host, default port dropped, IPv6 brackets kept.
 private static String origin(URI u){String host=u.getHost().toLowerCase(java.util.Locale.ROOT);return "https://"+host+(u.getPort()==-1||u.getPort()==443?"":":"+u.getPort());}
 // Same scheme as given (https or wss), same authority as the base, nothing hidden in the URL.
 static void sameOrigin(String base,String endpoint,String scheme)throws IOException {try{URI b=URI.create(base),u=URI.create(endpoint);if(!scheme.equals(u.getScheme())||!b.getRawAuthority().equals(u.getRawAuthority())||u.getUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null)throw new UserError(R.string.error_endpoint_is_outside_the_enrolled_server);}catch(IllegalArgumentException|NullPointerException e){throw new UserError(R.string.error_invalid_server_endpoint);}}
}
