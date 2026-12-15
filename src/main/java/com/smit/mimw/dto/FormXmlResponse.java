package com.smit.mimw.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Response of POST /mimv/form/confirm: the ET405AA XML that Ares saves on the user's computer. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FormXmlResponse {

    /** Suggested file name, e.g. MIMV_85145170630_20261101_405_1_1.xml */
    private String fileName;

    /** XML document (UTF-8 text) */
    private String xml;
}
