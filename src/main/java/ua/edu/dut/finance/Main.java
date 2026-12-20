package ua.edu.dut.finance;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;

public class Main {
    private static final String DB_URL = System.getenv().getOrDefault("DB_URL", "jdbc:postgresql://localhost:5432/finance_db");
    private static final String DB_USER = System.getenv().getOrDefault("DB_USER", "finance_user");
    private static final String DB_PASSWORD = System.getenv().getOrDefault("DB_PASSWORD", "finance_password");

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);

        // Головна сторінка
        server.createContext("/", Main::handleStaticIndex);

        // API: Клієнти (CRUD + пошук)
        server.createContext("/api/customers", Main::handleCustomers);

        // API: Фінансові продукти (перегляд)
        server.createContext("/api/products", Main::handleProducts);

        server.setExecutor(null);
        server.start();
        System.out.println("Server started on http://localhost:8080");
    }

    private static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
    }

    private static void handleStaticIndex(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestMethod().equalsIgnoreCase("GET")) {
            sendText(exchange, 405, "Method Not Allowed");
            return;
        }
        try (InputStream is = Main.class.getResourceAsStream("/public/index.html")) {
            if (is == null) {
                sendText(exchange, 404, "index.html not found");
                return;
            }
            byte[] bytes = is.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }
    }

    private static void handleProducts(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestMethod().equalsIgnoreCase("GET")) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        StringBuilder json = new StringBuilder("[");
        String sql = "SELECT id, name, product_type, interest_rate, term_months FROM financial_products ORDER BY id";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            boolean first = true;
            while (rs.next()) {
                if (!first) json.append(",");
                first = false;
                json.append(String.format(
                        "{\"id\":%d,\"name\":\"%s\",\"product_type\":\"%s\",\"interest_rate\":%s,\"term_months\":%d}",
                        rs.getInt("id"),
                        escapeJson(rs.getString("name")),
                        escapeJson(rs.getString("product_type")),
                        rs.getBigDecimal("interest_rate").toPlainString(),
                        rs.getInt("term_months")
                ));
            }
            json.append("]");
            sendJson(exchange, 200, json.toString());
        } catch (SQLException e) {
            sendJson(exchange, 500, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        }
    }

    private static void handleCustomers(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase();
        String path = exchange.getRequestURI().getPath();
        String query = exchange.getRequestURI().getRawQuery();

        try {
            if ("GET".equals(method)) {
                Map<String, String> params = parseQuery(query);
                String search = params.getOrDefault("q", "").trim();
                listCustomers(exchange, search);
            } else if ("POST".equals(method)) {
                Map<String, String> form = parseForm(exchange);
                createCustomer(exchange, form);
            } else if ("PUT".equals(method)) {
                Integer id = extractId(path);
                if (id == null) {
                    sendJson(exchange, 400, "{\"error\":\"Missing id\"}");
                    return;
                }
                Map<String, String> form = parseForm(exchange);
                updateCustomer(exchange, id, form);
            } else if ("DELETE".equals(method)) {
                Integer id = extractId(path);
                if (id == null) {
                    sendJson(exchange, 400, "{\"error\":\"Missing id\"}");
                    return;
                }
                deleteCustomer(exchange, id);
            } else {
                sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            }
        } catch (SQLException e) {
            sendJson(exchange, 500, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        }
    }

    private static void listCustomers(HttpExchange exchange, String search) throws SQLException, IOException {
        String sql = search.isEmpty()
                ? "SELECT id, full_name, tax_id, phone, email, created_at FROM customers ORDER BY id DESC"
                : "SELECT id, full_name, tax_id, phone, email, created_at FROM customers " +
                "WHERE LOWER(full_name) LIKE LOWER(?) OR tax_id LIKE ? ORDER BY id DESC";

        StringBuilder json = new StringBuilder("[");
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (!search.isEmpty()) {
                String pattern = "%" + search + "%";
                ps.setString(1, pattern);
                ps.setString(2, pattern);
            }
            try (ResultSet rs = ps.executeQuery()) {
                boolean first = true;
                while (rs.next()) {
                    if (!first) json.append(",");
                    first = false;
                    json.append(String.format(
                            "{\"id\":%d,\"full_name\":\"%s\",\"tax_id\":\"%s\",\"phone\":\"%s\",\"email\":\"%s\",\"created_at\":\"%s\"}",
                            rs.getInt("id"),
                            escapeJson(rs.getString("full_name")),
                            escapeJson(rs.getString("tax_id")),
                            escapeJson(rs.getString("phone")),
                            escapeJson(rs.getString("email")),
                            escapeJson(String.valueOf(rs.getTimestamp("created_at")))
                    ));
                }
            }
        }
        json.append("]");
        sendJson(exchange, 200, json.toString());
    }

    private static void createCustomer(HttpExchange exchange, Map<String, String> form) throws SQLException, IOException {
        String fullName = form.getOrDefault("full_name", "").trim();
        String taxId = form.getOrDefault("tax_id", "").trim();
        String phone = form.getOrDefault("phone", "").trim();
        String email = form.getOrDefault("email", "").trim();

        if (fullName.isEmpty() || taxId.isEmpty()) {
            sendJson(exchange, 400, "{\"error\":\"full_name and tax_id are required\"}");
            return;
        }

        String sql = "INSERT INTO customers (full_name, tax_id, phone, email) VALUES (?, ?, ?, ?) RETURNING id";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fullName);
            ps.setString(2, taxId);
            ps.setString(3, phone.isEmpty() ? null : phone);
            ps.setString(4, email.isEmpty() ? null : email);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                sendJson(exchange, 201, "{\"id\":" + rs.getInt(1) + "}");
            }
        }
    }

    private static void updateCustomer(HttpExchange exchange, int id, Map<String, String> form) throws SQLException, IOException {
        String fullName = form.getOrDefault("full_name", "").trim();
        String taxId = form.getOrDefault("tax_id", "").trim();
        String phone = form.getOrDefault("phone", "").trim();
        String email = form.getOrDefault("email", "").trim();

        String sql = "UPDATE customers SET full_name = ?, tax_id = ?, phone = ?, email = ? WHERE id = ?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fullName);
            ps.setString(2, taxId);
            ps.setString(3, phone.isEmpty() ? null : phone);
            ps.setString(4, email.isEmpty() ? null : email);
            ps.setInt(5, id);
            int updated = ps.executeUpdate();
            if (updated == 0) {
                sendJson(exchange, 404, "{\"error\":\"Not found\"}");
            } else {
                sendJson(exchange, 200, "{\"updated\":true}");
            }
        }
    }

    private static void deleteCustomer(HttpExchange exchange, int id) throws SQLException, IOException {
        String sql = "DELETE FROM customers WHERE id = ?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            int deleted = ps.executeUpdate();
            if (deleted == 0) {
                sendJson(exchange, 404, "{\"error\":\"Not found\"}");
            } else {
                sendJson(exchange, 200, "{\"deleted\":true}");
            }
        }
    }

    private static Integer extractId(String path) {
        String[] parts = path.split("/");
        if (parts.length < 4) return null;
        try {
            return Integer.parseInt(parts[3]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Map<String, String> parseForm(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        return parseQuery(body);
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> result = new HashMap<>();
        if (query == null || query.isEmpty()) return result;
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                result.put(k, v);
            }
        }
        return result;
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendText(HttpExchange exchange, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}