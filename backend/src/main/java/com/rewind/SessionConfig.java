package com.rewind;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.session.web.http.*;

@Configuration
class SessionConfig {

  @Bean
  CookieSerializer cookieSerializer(
    @Value("${server.servlet.session.cookie.secure:false}") boolean secure
  ) {
    var serializer = new DefaultCookieSerializer();
    serializer.setCookieName("REWIND_SESSION");
    serializer.setUseBase64Encoding(false);
    serializer.setUseHttpOnlyCookie(true);
    serializer.setUseSecureCookie(secure);
    serializer.setSameSite("Strict");
    serializer.setCookiePath("/");
    return serializer;
  }
}
