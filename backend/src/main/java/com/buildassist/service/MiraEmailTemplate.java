package com.buildassist.service;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class MiraEmailTemplate {

    public String render(
            String preheader,
            String eyebrow,
            String title,
            String introduction,
            String actionLabel,
            String actionLink,
            String detail,
            String footer,
            String signature) {
        String actionSection = hasText(actionLabel) && hasText(actionLink)
                ? """
                  <div style="padding:28px 0 20px;">
                    <a href="{{LINK}}" style="display:inline-block;padding:14px 22px;border-radius:8px;background-color:#245de5;color:#ffffff;font-size:15px;font-weight:700;text-decoration:none;">{{ACTION}}</a>
                  </div>
                  <p style="margin:0;font-size:13px;line-height:1.6;color:#687b98;">Ha a gomb nem működik, másold ezt a hivatkozást a böngésződ címsorába:</p>
                  <p style="margin:8px 0 0;word-break:break-all;font-size:12px;line-height:1.6;color:#245de5;">{{LINK}}</p>
                  """
                .replace("{{LINK}}", HtmlUtils.htmlEscape(actionLink))
                .replace("{{ACTION}}", HtmlUtils.htmlEscape(actionLabel))
                : "";
        String detailSection = hasText(detail)
                ? """
                  <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="margin-top:20px;background-color:#f3f8ff;border:1px solid #e5efff;border-radius:8px;">
                    <tr><td style="padding:14px 16px;font-size:13px;line-height:1.6;color:#203f99;">{{DETAIL}}</td></tr>
                  </table>
                  """
                .replace("{{DETAIL}}", HtmlUtils.htmlEscape(detail))
                : "";
        String signatureSection = hasText(signature)
                ? """
                  <p style="margin:22px 0 0;white-space:pre-line;font-size:14px;line-height:1.7;color:#52647f;">{{SIGNATURE}}</p>
                  """
                .replace("{{SIGNATURE}}", HtmlUtils.htmlEscape(signature))
                : "";

        return """
                <!doctype html>
                <html lang="hu">
                  <body style="margin:0;padding:0;background-color:#f3f6fb;font-family:Arial,Helvetica,sans-serif;color:#172b4d;">
                    <div style="display:none;max-height:0;overflow:hidden;opacity:0;">{{PREVIEW}}</div>
                    <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f3f6fb;padding:32px 12px;">
                      <tr><td align="center">
                        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="max-width:560px;background-color:#ffffff;border:1px solid #e4e9f1;border-radius:16px;overflow:hidden;">
                          <tr><td style="padding:24px 32px;background-color:#142346;">
                            <span style="font-size:22px;font-weight:700;letter-spacing:2px;color:#ffffff;">MIRA</span>
                            <span style="display:block;margin-top:5px;font-size:11px;letter-spacing:1.4px;color:#b9d1ff;">AJÁNLATKÉSZÍTÉS EGYSZERŰBBEN</span>
                          </td></tr>
                          <tr><td style="padding:36px 32px 20px;">
                            <p style="margin:0 0 12px;font-size:12px;font-weight:700;letter-spacing:1.3px;color:#245de5;">{{EYEBROW}}</p>
                            <h1 style="margin:0 0 16px;font-size:26px;line-height:1.25;color:#142346;">{{TITLE}}</h1>
                            <p style="margin:0;white-space:pre-line;font-size:16px;line-height:1.65;color:#52647f;">{{INTRO}}</p>
                            {{ACTION_SECTION}}
                            {{DETAIL_SECTION}}
                            {{SIGNATURE_SECTION}}
                          </td></tr>
                          <tr><td style="padding:20px 32px 28px;border-top:1px solid #edf1f7;">
                            <p style="margin:0;font-size:13px;line-height:1.6;color:#687b98;">{{FOOTER}}</p>
                            <p style="margin:18px 0 0;font-size:12px;color:#8a98ad;">MIRA · Ajánlatkészítés egyszerűbben</p>
                          </td></tr>
                        </table>
                      </td></tr>
                    </table>
                  </body>
                </html>
                """
                .replace("{{PREVIEW}}", HtmlUtils.htmlEscape(preheader))
                .replace("{{EYEBROW}}", HtmlUtils.htmlEscape(eyebrow))
                .replace("{{TITLE}}", HtmlUtils.htmlEscape(title))
                .replace("{{INTRO}}", HtmlUtils.htmlEscape(introduction))
                .replace("{{ACTION_SECTION}}", actionSection)
                .replace("{{DETAIL_SECTION}}", detailSection)
                .replace("{{FOOTER}}", HtmlUtils.htmlEscape(footer))
                .replace("{{SIGNATURE_SECTION}}", signatureSection);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
