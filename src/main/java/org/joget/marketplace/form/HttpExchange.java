package org.joget.marketplace.form;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;

/** The part of a servlet request and response the plugin uses, so one code path serves javax (DX 8) and jakarta (DX 9). */
interface HttpExchange {

    String getMethod();

    String getParameter(String name);

    BufferedReader getReader() throws IOException;

    void setContentType(String type);

    PrintWriter getWriter() throws IOException;

    void sendError(int status, String message) throws IOException;
}
