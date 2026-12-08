package org.joget.marketplace.form;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** jakarta.servlet (DX 9) servlet exchange. Only loaded on the Joget that calls the matching webService method. */
class JakartaExchange implements HttpExchange {

    private final HttpServletRequest request;
    private final HttpServletResponse response;

    JakartaExchange(HttpServletRequest request, HttpServletResponse response) {
        this.request = request;
        this.response = response;
    }

    public String getMethod() {
        return request.getMethod();
    }

    public String getParameter(String name) {
        return request.getParameter(name);
    }

    public BufferedReader getReader() throws IOException {
        return request.getReader();
    }

    public void setContentType(String type) {
        response.setContentType(type);
    }

    public PrintWriter getWriter() throws IOException {
        return response.getWriter();
    }

    public void sendError(int status, String message) throws IOException {
        response.sendError(status, message);
    }
}
