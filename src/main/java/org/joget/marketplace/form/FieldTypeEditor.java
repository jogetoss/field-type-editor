package org.joget.marketplace.form;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.joget.apps.app.dao.FormDefinitionDao;
import org.joget.apps.app.model.AppDefinition;
import org.joget.apps.app.model.FormDefinition;
import org.joget.apps.app.model.UiHtmlInjectorPluginAbstract;
import org.joget.apps.app.service.AppUtil;
import org.joget.apps.form.dao.FormDataDao;
import org.joget.apps.form.dao.FormDataDaoImpl;
import org.joget.apps.form.model.AbstractSubForm;
import org.joget.apps.form.model.Element;
import org.joget.apps.form.model.FormContainer;
import org.joget.apps.form.service.FormService;
import org.joget.apps.form.service.FormUtil;
import org.joget.commons.util.LogUtil;
import org.joget.plugin.base.PluginManager;
import org.joget.plugin.base.PluginWebSupport;
import org.joget.workflow.model.service.WorkflowUserManager;
import org.joget.workflow.util.WorkflowUtil;
import org.json.JSONArray;
import org.json.JSONObject;

public class FieldTypeEditor extends UiHtmlInjectorPluginAbstract implements PluginWebSupport {

    private static final Pattern VALID_IDENTIFIER = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]*$");

    private enum DbType {
        MYSQL, ORACLE, MSSQL, POSTGRESQL, UNKNOWN
    }

    @Override
    public String getName() {
        return "FieldTypeEditor";
    }

    @Override
    public String getVersion() {
        return "9.0.1";
    }

    @Override
    public String getDescription() {
        return "Change form field data types in the database";
    }

    public String getLabel() {
        return "Field Type Editor";
    }

    public String getClassName() {
        return getClass().getName();
    }

    public String getPropertyOptions() {
        return "";
    }

    @Override
    public String[] getInjectUrlPatterns() {
        return new String[]{
            "/web/console/app/*/*/form/builder/*"
        };
    }

    @Override
    public boolean isIncludeForAjaxThemePageSwitching() {
        return false;
    }

    @Override
    public String getHtml(HttpServletRequest request) {
        PluginManager pluginManager = (PluginManager) AppUtil.getApplicationContext().getBean("pluginManager");
        Map data = new HashMap();
        data.put("plugin", this);
        data.put("request", request);
        String html = pluginManager.getPluginFreeMarkerTemplate(data, getClassName(), "/templates/FieldTypeEditor.ftl", null);
        return html;
    }

    @Override
    public void webService(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        try {
            WorkflowUserManager wum = (WorkflowUserManager) AppUtil.getApplicationContext().getBean("workflowUserManager");
            String currentUsername = WorkflowUtil.getCurrentUsername();
            if (currentUsername == null || (!wum.isCurrentUserInRole("ROLE_ADMIN") && !wum.isCurrentUserInRole("ROLE_APP_DESIGNER"))) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Access denied");
                return;
            }

            String method = request.getMethod();
            String action = request.getParameter("action");

            if ("GET".equals(method) && "getColumns".equals(action)) {
                handleGetColumns(request, response);
            } else if ("GET".equals(method) && "getRowSizeInfo".equals(action)) {
                handleGetRowSizeInfo(request, response);
            } else if ("POST".equals(method) && "alter".equals(action)) {
                handleAlterColumn(request, response);
            } else if ("POST".equals(method) && "dropColumn".equals(action)) {
                handleDropColumn(request, response);
            } else if ("POST".equals(method) && "checkOrphanedData".equals(action)) {
                handleCheckOrphanedData(request, response);
            } else if ("GET".equals(method) && "sampleColumnData".equals(action)) {
                handleSampleColumnData(request, response);
            } else if ("GET".equals(method) && "getUsedColumns".equals(action)) {
                handleGetUsedColumns(request, response);
            } else {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid action");
            }
        } catch (Exception e) {
            LogUtil.error(getClassName(), e, "");
            response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    // ── DB helpers ─────────────────────────────────────────────────────────────

    private DbType detectDbType(Connection con) {
        try {
            String p = con.getMetaData().getDatabaseProductName().toLowerCase();
            if (p.contains("mysql") || p.contains("mariadb")) {
                return DbType.MYSQL;
            }
            if (p.contains("oracle")) {
                return DbType.ORACLE;
            }
            if (p.contains("microsoft sql server") || p.contains("sql server")) {
                return DbType.MSSQL;
            }
            if (p.contains("postgresql") || p.contains("postgre")) {
                return DbType.POSTGRESQL;
            }
        } catch (Exception ignored) {
        }
        return DbType.UNKNOWN;
    }

    private String quoteIdentifier(String name, DbType dbType) {
        switch (dbType) {
            case MSSQL:
                return "[" + name.replace("]", "]]") + "]";
            case ORACLE:
            case POSTGRESQL:
                return "\"" + name.replace("\"", "\"\"") + "\"";
            default:
                return "`" + name.replace("`", "``") + "`"; // MySQL / UNKNOWN
        }
    }

    private String getCatalogParam(Connection con, DbType dbType) {
        try {
            switch (dbType) {
                case ORACLE:
                case POSTGRESQL:
                    return null;
                default:
                    return con.getCatalog();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private String getSchemaParam(Connection con, DbType dbType) {
        try {
            switch (dbType) {
                case ORACLE:
                    return con.getMetaData().getUserName();
                case POSTGRESQL: {
                    String s = con.getSchema();
                    return (s != null && !s.isEmpty()) ? s : "public";
                }
                case MSSQL:
                    return "dbo";
                default:
                    return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Oracle stores unquoted identifiers in uppercase. */
    private String normalizeForMeta(String name, DbType dbType) {
        return dbType == DbType.ORACLE ? name.toUpperCase() : name;
    }

    /** Case-insensitive custom-column check (needed for Oracle uppercase column names). */
    private boolean isCustomColumn(String colName, DbType dbType) {
        return colName.toLowerCase().startsWith(FormDataDaoImpl.FORM_PREFIX_COLUMN.toLowerCase());
    }

    private List<String> getAllowedTypes(DbType dbType) {
        List<String> types = new ArrayList<>();
        switch (dbType) {
            case ORACLE:
                for (int s : new int[]{50, 100, 255, 500, 1000, 2000}) {
                    types.add("VARCHAR2(" + s + ")");
                }
                types.add("CLOB");
                types.add("NUMBER");
                types.add("NUMBER(10,2)");
                types.add("NUMBER(19,4)");
                types.add("DATE");
                types.add("TIMESTAMP");
                types.add("NUMBER(1)");
                break;
            case MSSQL:
                for (int s : new int[]{50, 100, 255, 500, 1000, 2000}) {
                    types.add("NVARCHAR(" + s + ")");
                }
                for (int s : new int[]{50, 100, 255, 500, 1000, 2000}) {
                    types.add("VARCHAR(" + s + ")");
                }
                types.add("NVARCHAR(MAX)");
                types.add("VARCHAR(MAX)");
                types.add("INT");
                types.add("BIGINT");
                types.add("DECIMAL(10,2)");
                types.add("DECIMAL(19,4)");
                types.add("DATE");
                types.add("DATETIME");
                types.add("BIT");
                break;
            case POSTGRESQL:
                for (int s : new int[]{50, 100, 255, 500, 1000, 2000}) {
                    types.add("VARCHAR(" + s + ")");
                }
                types.add("TEXT");
                types.add("INTEGER");
                types.add("BIGINT");
                types.add("NUMERIC(10,2)");
                types.add("NUMERIC(19,4)");
                types.add("DATE");
                types.add("TIMESTAMP");
                types.add("BOOLEAN");
                break;
            default: // MYSQL / UNKNOWN
                for (int s : new int[]{50, 100, 255, 500, 1000, 2000}) {
                    types.add("VARCHAR(" + s + ")");
                }
                types.add("TEXT");
                types.add("MEDIUMTEXT");
                types.add("LONGTEXT");
                types.add("INT");
                types.add("BIGINT");
                types.add("DECIMAL(10,2)");
                types.add("DECIMAL(19,4)");
                types.add("DATE");
                types.add("DATETIME");
                types.add("TINYINT(1)");
                break;
        }
        return types;
    }

    private String buildAlterColumnSql(String quotedTable, String quotedColumn, String newType, DbType dbType) {
        switch (dbType) {
            case ORACLE:
                return "ALTER TABLE " + quotedTable + " MODIFY " + quotedColumn + " " + newType;
            case MSSQL:
                return "ALTER TABLE " + quotedTable + " ALTER COLUMN " + quotedColumn + " " + newType;
            case POSTGRESQL:
                return "ALTER TABLE " + quotedTable + " ALTER COLUMN " + quotedColumn + " TYPE " + newType;
            default:
                return "ALTER TABLE " + quotedTable + " MODIFY COLUMN " + quotedColumn + " " + newType;
        }
    }

    private String buildSampleQuery(String quotedTable, String quotedColumn, int limit, DbType dbType) {
        String notNull = quotedColumn + " IS NOT NULL AND " + quotedColumn + " != ''";
        switch (dbType) {
            case MSSQL:
                return "SELECT DISTINCT TOP " + limit + " " + quotedColumn + " FROM " + quotedTable + " WHERE " + notNull;
            case ORACLE:
                return "SELECT DISTINCT " + quotedColumn + " FROM " + quotedTable + " WHERE " + notNull + " AND ROWNUM <= " + limit;
            default:
                return "SELECT DISTINCT " + quotedColumn + " FROM " + quotedTable + " WHERE " + notNull + " LIMIT " + limit;
        }
    }

    private String buildExistsQuery(String quotedTable, String quotedColumn, DbType dbType) {
        String notNull = quotedColumn + " IS NOT NULL AND " + quotedColumn + " != ''";
        switch (dbType) {
            case MSSQL:
                return "SELECT TOP 1 1 FROM " + quotedTable + " WHERE " + notNull;
            case ORACLE:
                return "SELECT 1 FROM " + quotedTable + " WHERE " + notNull + " AND ROWNUM <= 1";
            default:
                return "SELECT 1 FROM " + quotedTable + " WHERE " + notNull + " LIMIT 1";
        }
    }

    // ── Handlers ───────────────────────────────────────────────────────────────

    private void handleGetColumns(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String tableName = request.getParameter("tableName");
        if (tableName == null || tableName.isEmpty() || !VALID_IDENTIFIER.matcher(tableName).matches()) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid table name");
            return;
        }

        String fullTableName = FormDataDaoImpl.FORM_PREFIX_TABLE_NAME + tableName;
        DataSource ds = (DataSource) AppUtil.getApplicationContext().getBean("setupDataSource");
        Connection con = null;
        ResultSet colRs = null;

        try {
            con = ds.getConnection();
            DbType dbType = detectDbType(con);
            String catalog = getCatalogParam(con, dbType);
            String schema = getSchemaParam(con, dbType);
            String normalizedTable = normalizeForMeta(fullTableName, dbType);

            DatabaseMetaData md = con.getMetaData();
            ResultSet tableRs = md.getTables(catalog, schema, normalizedTable, new String[]{"TABLE"});
            boolean tableExists = tableRs.next();
            tableRs.close();

            if (!tableExists) {
                JSONObject result = new JSONObject();
                result.put("columns", new JSONArray());
                result.put("tableName", fullTableName);
                result.put("exists", false);
                response.setContentType("application/json");
                response.getWriter().write(result.toString());
                return;
            }

            List<JSONObject> columnList = new ArrayList<>();
            colRs = md.getColumns(catalog, schema, normalizedTable, null);
            while (colRs.next()) {
                String colName = colRs.getString("COLUMN_NAME");
                String typeName = colRs.getString("TYPE_NAME");
                int columnSize = colRs.getInt("COLUMN_SIZE");
                int decimalDigits = colRs.getInt("DECIMAL_DIGITS");
                boolean isNullable = "YES".equals(colRs.getString("IS_NULLABLE"));
                boolean isCustom = isCustomColumn(colName, dbType);

                JSONObject col = new JSONObject();
                col.put("name", colName);
                col.put("typeName", typeName.toUpperCase());
                col.put("columnSize", columnSize);
                col.put("decimalDigits", decimalDigits);
                col.put("nullable", isNullable);
                col.put("isCustom", isCustom);
                col.put("isEditable", true);
                col.put("displayType", buildDisplayType(typeName.toUpperCase(), columnSize, decimalDigits));
                columnList.add(col);
            }

            List<JSONObject> systemCols = new ArrayList<>();
            List<JSONObject> customCols = new ArrayList<>();
            for (JSONObject col : columnList) {
                if (col.optBoolean("isCustom")) {
                    customCols.add(col);
                } else {
                    systemCols.add(col);
                }
            }
            customCols.sort(Comparator.comparing(c -> c.optString("name")));
            systemCols.addAll(customCols);

            JSONArray columns = new JSONArray();
            systemCols.forEach(columns::put);

            JSONArray allowedTypesArr = new JSONArray();
            for (String t : getAllowedTypes(dbType)) {
                allowedTypesArr.put(t);
            }

            JSONObject result = new JSONObject();
            result.put("columns", columns);
            result.put("tableName", fullTableName);
            result.put("exists", true);
            result.put("dbType", dbType.name().toLowerCase());
            result.put("allowedTypes", allowedTypesArr);
            response.setContentType("application/json");
            response.getWriter().write(result.toString());
        } finally {
            if (colRs != null) try {
                colRs.close();
            } catch (Exception ignored) {
            }
            if (con != null) try {
                con.close();
            } catch (Exception ignored) {
            }
        }
    }

    private boolean isStrictModeEnabled(Connection con) {

        Statement stmt = null;
        ResultSet rs = null;

        try {

            stmt = con.createStatement();

            rs = stmt.executeQuery(
                    "SELECT @@SESSION.sql_mode"
            );

            if (rs.next()) {

                String sqlMode = rs.getString(1);

                LogUtil.info(
                        getClassName(),
                        "Current SESSION SQL_MODE=[" + sqlMode + "]"
                );

                if (sqlMode == null) {
                    return false;
                }

                sqlMode = sqlMode.toUpperCase();

                return sqlMode.contains("STRICT_TRANS_TABLES")
                        || sqlMode.contains("STRICT_ALL_TABLES");
            }

        } catch (Exception e) {

            LogUtil.warn(
                    getClassName(),
                    "Unable to determine SQL strict mode: " + e.getMessage()
            );

        } finally {

            if (rs != null) {
                try {
                    rs.close();
                } catch (Exception ignored) {
                }
            }

            if (stmt != null) {
                try {
                    stmt.close();
                } catch (Exception ignored) {
                }
            }
        }

        return false;
    }

    private String buildDisplayType(String typeName, int columnSize, int decimalDigits) {
        switch (typeName.toUpperCase()) {
            case "VARCHAR":
            case "NVARCHAR":
            case "VARCHAR2":
            case "NVARCHAR2":
                if (columnSize < 0) {
                    return typeName.toUpperCase() + "(MAX)";
                }
                return typeName.toUpperCase() + "(" + columnSize + ")";
            case "DECIMAL":
            case "NUMERIC":
                return "DECIMAL(" + columnSize + "," + decimalDigits + ")";
            case "NUMBER": // Oracle
                if (decimalDigits > 0) {
                    return "NUMBER(" + columnSize + "," + decimalDigits + ")";
                }
                if (columnSize > 0 && columnSize < 38) {
                    return "NUMBER(" + columnSize + ")";
                }
                return "NUMBER";
            case "TINYINT":
                return columnSize == 1 ? "TINYINT(1)" : "TINYINT";
            case "INT4":
            case "INTEGER":
                return "INT";
            case "INT8":
                return "BIGINT";
            case "BOOL":
            case "BOOLEAN":
                return "BOOLEAN";
            case "BPCHAR":
                return "CHAR(" + columnSize + ")";
            case "FLOAT4":
                return "FLOAT";
            case "FLOAT8":
                return "DOUBLE";
            default:
                return typeName.toUpperCase();
        }
    }

    private void handleAlterColumn(HttpServletRequest request, HttpServletResponse response) throws Exception {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = request.getReader().readLine()) != null) {
            sb.append(line);
        }

        JSONObject body = new JSONObject(sb.toString());
        String tableName = body.getString("tableName");
        String columnName = body.getString("columnName");
        String newType = body.getString("newType");

        if (!VALID_IDENTIFIER.matcher(tableName).matches()) {
            sendJsonError(response, "Invalid table name");
            return;
        }
        if (!VALID_IDENTIFIER.matcher(columnName).matches()) {
            sendJsonError(response, "Invalid column name");
            return;
        }
        if (!columnName.toLowerCase().startsWith(FormDataDaoImpl.FORM_PREFIX_COLUMN.toLowerCase())) {
            sendJsonError(response, "Column cannot be altered: " + columnName);
            return;
        }

        String fullTableName = FormDataDaoImpl.FORM_PREFIX_TABLE_NAME + tableName;
        DataSource ds = (DataSource) AppUtil.getApplicationContext().getBean("setupDataSource");
        Connection con = null;
        Statement stmt = null;

        try {
            con = ds.getConnection();
            DbType dbType = detectDbType(con);

            if (dbType == DbType.MYSQL || dbType == DbType.UNKNOWN) {

                if (!isStrictModeEnabled(con)) {

                    LogUtil.warn(
                            getClassName(),
                            "Blocked ALTER because SQL strict mode is disabled"
                    );

                    sendJsonError(
                            response,
                            "Database SQL strict mode is disabled. "
                            + "Field Type Editor requires STRICT_TRANS_TABLES "
                            + "or STRICT_ALL_TABLES to safely perform schema changes. "
                            + "Please enable SQL strict mode and try again."
                    );

                    return;
                }
            }

            if (!getAllowedTypes(dbType).contains(newType.toUpperCase())) {
                sendJsonError(response, "Data type not allowed: " + newType);
                return;
            }

            String catalog = getCatalogParam(con, dbType);
            String schema = getSchemaParam(con, dbType);
            String normalizedTable = normalizeForMeta(fullTableName, dbType);
            String normalizedColumn = normalizeForMeta(columnName, dbType);

            DatabaseMetaData md = con.getMetaData();
            ResultSet colRs = md.getColumns(catalog, schema, normalizedTable, normalizedColumn);
            boolean colExists = colRs.next();
            colRs.close();

            if (!colExists) {
                sendJsonError(response, "Column " + columnName + " does not exist in " + fullTableName);
                return;
            }

            String quotedTable = quoteIdentifier(fullTableName, dbType);
            String quotedColumn = quoteIdentifier(columnName, dbType);
            String sql = buildAlterColumnSql(quotedTable, quotedColumn, newType, dbType);
            LogUtil.info(getClassName(), "Altering column: " + sql);

            stmt = con.createStatement();
            stmt.execute(sql);

            FormDataDao formDataDao = (FormDataDao) AppUtil.getApplicationContext().getBean("formDataDao");
            formDataDao.clearFormTableCache(tableName);

            JSONObject result = new JSONObject();
            result.put("success", true);
            result.put("message", "Column " + columnName + " altered to " + newType);
            response.setContentType("application/json");
            response.getWriter().write(result.toString());
        } catch (Exception e) {
            LogUtil.error(getClassName(), e, "Failed to alter column");
            sendJsonError(response, "Failed to alter column: " + e.getMessage());
        } finally {
            if (stmt != null) try {
                stmt.close();
            } catch (Exception ignored) {
            }
            if (con != null) try {
                con.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void handleDropColumn(HttpServletRequest request, HttpServletResponse response) throws Exception {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = request.getReader().readLine()) != null) {
            sb.append(line);
        }

        JSONObject body = new JSONObject(sb.toString());
        String tableName = body.getString("tableName");
        String columnName = body.getString("columnName");

        if (!VALID_IDENTIFIER.matcher(tableName).matches()) {
            sendJsonError(response, "Invalid table name");
            return;
        }
        if (!VALID_IDENTIFIER.matcher(columnName).matches()) {
            sendJsonError(response, "Invalid column name");
            return;
        }
        if (!columnName.toLowerCase().startsWith(FormDataDaoImpl.FORM_PREFIX_COLUMN.toLowerCase())) {
            sendJsonError(response, "Column cannot be dropped: " + columnName);
            return;
        }

        String fullTableName = FormDataDaoImpl.FORM_PREFIX_TABLE_NAME + tableName;
        DataSource ds = (DataSource) AppUtil.getApplicationContext().getBean("setupDataSource");
        Connection con = null;
        Statement stmt = null;

        try {
            con = ds.getConnection();
            DbType dbType = detectDbType(con);
            String catalog = getCatalogParam(con, dbType);
            String schema = getSchemaParam(con, dbType);
            String normalizedTable = normalizeForMeta(fullTableName, dbType);
            String normalizedColumn = normalizeForMeta(columnName, dbType);

            DatabaseMetaData md = con.getMetaData();
            ResultSet colRs = md.getColumns(catalog, schema, normalizedTable, normalizedColumn);
            boolean colExists = colRs.next();
            colRs.close();

            if (!colExists) {
                sendJsonError(response, "Column " + columnName + " does not exist in " + fullTableName);
                return;
            }

            String quotedTable = quoteIdentifier(fullTableName, dbType);
            String quotedColumn = quoteIdentifier(columnName, dbType);
            String sql = "ALTER TABLE " + quotedTable + " DROP COLUMN " + quotedColumn;
            LogUtil.info(getClassName(), "Dropping column: " + sql);

            stmt = con.createStatement();
            stmt.execute(sql);

            FormDataDao formDataDao = (FormDataDao) AppUtil.getApplicationContext().getBean("formDataDao");
            formDataDao.clearFormTableCache(tableName);

            JSONObject result = new JSONObject();
            result.put("success", true);
            result.put("message", "Column " + columnName + " dropped");
            response.setContentType("application/json");
            response.getWriter().write(result.toString());
        } catch (Exception e) {
            LogUtil.error(getClassName(), e, "Failed to drop column");
            sendJsonError(response, "Failed to drop column: " + e.getMessage());
        } finally {
            if (stmt != null) try {
                stmt.close();
            } catch (Exception ignored) {
            }
            if (con != null) try {
                con.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void handleGetRowSizeInfo(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String tableName = request.getParameter("tableName");
        if (tableName == null || tableName.isEmpty() || !VALID_IDENTIFIER.matcher(tableName).matches()) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid table name");
            return;
        }

        String fullTableName = FormDataDaoImpl.FORM_PREFIX_TABLE_NAME + tableName;
        DataSource ds = (DataSource) AppUtil.getApplicationContext().getBean("setupDataSource");
        Connection con = null;

        try {
            con = ds.getConnection();
            DbType dbType = detectDbType(con);
            String catalog = getCatalogParam(con, dbType);
            String schema = getSchemaParam(con, dbType);
            String normalizedTable = normalizeForMeta(fullTableName, dbType);

            DatabaseMetaData md = con.getMetaData();
            ResultSet tableRs = md.getTables(catalog, schema, normalizedTable, new String[]{"TABLE"});
            boolean tableExists = tableRs.next();
            tableRs.close();

            if (!tableExists) {
                JSONObject result = new JSONObject();
                result.put("exists", false);
                result.put("tableName", fullTableName);
                response.setContentType("application/json");
                response.getWriter().write(result.toString());
                return;
            }

            List<JSONObject> columnList = new ArrayList<>();
            int totalEstimatedBytes = 0;
            int rowSizeLimit = getRowSizeLimit(dbType);

            if (dbType == DbType.MYSQL || dbType == DbType.UNKNOWN) {
                // MySQL-specific: query INFORMATION_SCHEMA for full column type info and index info
                rowSizeLimit = 8126;
                String colSql = "SELECT COLUMN_NAME, COLUMN_TYPE, DATA_TYPE, CHARACTER_MAXIMUM_LENGTH, "
                        + "NUMERIC_PRECISION, NUMERIC_SCALE, COLUMN_KEY "
                        + "FROM INFORMATION_SCHEMA.COLUMNS "
                        + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? "
                        + "ORDER BY ORDINAL_POSITION";
                PreparedStatement colStmt = con.prepareStatement(colSql);
                colStmt.setString(1, con.getCatalog());
                colStmt.setString(2, fullTableName);
                ResultSet colRs = colStmt.executeQuery();
                while (colRs.next()) {
                    String colName = colRs.getString("COLUMN_NAME");
                    String columnType = colRs.getString("COLUMN_TYPE");
                    String dataType = colRs.getString("DATA_TYPE");
                    long charMaxLen = colRs.getLong("CHARACTER_MAXIMUM_LENGTH");
                    int numericPrecision = colRs.getInt("NUMERIC_PRECISION");
                    int numericScale = colRs.getInt("NUMERIC_SCALE");
                    String columnKey = colRs.getString("COLUMN_KEY");

                    boolean isOffPage = isOffPageType(dataType);
                    int estimatedBytes = estimateInlineBytes(dataType, charMaxLen, numericPrecision, numericScale);
                    boolean isCustom = isCustomColumn(colName, dbType);
                    totalEstimatedBytes += estimatedBytes;

                    JSONObject col = new JSONObject();
                    col.put("name", colName);
                    col.put("columnType", columnType);
                    col.put("dataType", dataType);
                    col.put("charMaxLength", charMaxLen);
                    col.put("estimatedBytes", estimatedBytes);
                    col.put("isOffPage", isOffPage);
                    col.put("indexed", columnKey != null && !columnKey.isEmpty());
                    col.put("isCustom", isCustom);
                    columnList.add(col);
                }
                colRs.close();
                colStmt.close();
            } else {
                // Oracle, MSSQL, PostgreSQL: use JDBC DatabaseMetaData (cross-platform)

                // Build set of indexed column names first
                Set<String> indexedColumns = new HashSet<>();
                try {
                    ResultSet idxRs = md.getIndexInfo(catalog, schema, normalizedTable, false, true);
                    while (idxRs.next()) {
                        String idxColName = idxRs.getString("COLUMN_NAME");
                        if (idxColName != null) {
                            indexedColumns.add(idxColName.toLowerCase());
                        }
                    }
                    idxRs.close();
                } catch (Exception ignored) {
                }

                ResultSet colRs = md.getColumns(catalog, schema, normalizedTable, null);
                while (colRs.next()) {
                    String colName = colRs.getString("COLUMN_NAME");
                    String typeName = colRs.getString("TYPE_NAME");
                    int columnSize = colRs.getInt("COLUMN_SIZE");
                    int decimalDigits = colRs.getInt("DECIMAL_DIGITS");
                    boolean isCustom = isCustomColumn(colName, dbType);

                    int estimatedBytes = estimateNonMysqlInlineBytes(dbType, typeName, columnSize, decimalDigits);
                    boolean isOffPage = isNonMysqlOffPageType(dbType, typeName);
                    totalEstimatedBytes += estimatedBytes;

                    JSONObject col = new JSONObject();
                    col.put("name", colName);
                    col.put("columnType", buildDisplayType(typeName.toUpperCase(), columnSize, decimalDigits));
                    col.put("dataType", typeName.toLowerCase());
                    col.put("charMaxLength", columnSize);
                    col.put("estimatedBytes", estimatedBytes);
                    col.put("isOffPage", isOffPage);
                    col.put("indexed", indexedColumns.contains(colName.toLowerCase()));
                    col.put("isCustom", isCustom);
                    columnList.add(col);
                }
                colRs.close();
            }

            // System columns first, then custom (c_) columns alphabetically
            List<JSONObject> sysCols = new ArrayList<>();
            List<JSONObject> custCols = new ArrayList<>();
            for (JSONObject col : columnList) {
                if (col.optBoolean("isCustom")) {
                    custCols.add(col);
                } else {
                    sysCols.add(col);
                }
            }
            custCols.sort(Comparator.comparing(c -> c.optString("name")));
            sysCols.addAll(custCols);

            JSONArray columns = new JSONArray();
            sysCols.forEach(columns::put);

            // Query indexes (cross-platform via JDBC)
            Map<String, JSONObject> indexMap = new LinkedHashMap<>();
            try {
                ResultSet idxRs = md.getIndexInfo(catalog, schema, normalizedTable, false, false);
                while (idxRs.next()) {
                    if (idxRs.getShort("TYPE") == DatabaseMetaData.tableIndexStatistic) {
                        continue;
                    }
                    String idxName = idxRs.getString("INDEX_NAME");
                    String idxCol = idxRs.getString("COLUMN_NAME");
                    if (idxName == null || idxCol == null) {
                        continue;
                    }
                    boolean nonUnique = idxRs.getBoolean("NON_UNIQUE");
                    if (!indexMap.containsKey(idxName)) {
                        JSONObject idxObj = new JSONObject();
                        idxObj.put("keyName", idxName);
                        idxObj.put("nonUnique", nonUnique ? 1 : 0);
                        idxObj.put("columns", new JSONArray());
                        indexMap.put(idxName, idxObj);
                    }
                    JSONObject colEntry = new JSONObject();
                    colEntry.put("columnName", idxCol);
                    colEntry.put("subPart", JSONObject.NULL);
                    indexMap.get(idxName).getJSONArray("columns").put(colEntry);
                }
                idxRs.close();
            } catch (Exception e) {
                LogUtil.debug(getClassName(), "Could not query indexes: " + e.getMessage());
            }
            JSONArray indexesArr = new JSONArray();
            indexMap.values().forEach(indexesArr::put);

            JSONObject result = new JSONObject();
            result.put("tableName", fullTableName);
            result.put("exists", true);
            result.put("columns", columns);
            result.put("totalEstimatedBytes", totalEstimatedBytes);
            result.put("rowSizeLimit", rowSizeLimit);
            result.put("indexKeyLimit", getIndexKeyLimit(dbType));
            result.put("indexes", indexesArr);
            response.setContentType("application/json");
            response.getWriter().write(result.toString());
        } finally {
            if (con != null) try {
                con.close();
            } catch (Exception ignored) {
            }
        }
    }

    private boolean isOffPageType(String dataType) {
        String dt = dataType.toUpperCase();
        return dt.equals("TEXT") || dt.equals("MEDIUMTEXT") || dt.equals("LONGTEXT") || dt.equals("TINYTEXT")
                || dt.equals("BLOB") || dt.equals("MEDIUMBLOB") || dt.equals("LONGBLOB") || dt.equals("TINYBLOB")
                || dt.equals("JSON");
    }

    private int getRowSizeLimit(DbType dbType) {
        switch (dbType) {
            case MYSQL:
                return 8126;  // InnoDB DYNAMIC, 16KB page
            case MSSQL:
                return 8060;  // 8KB page minus overhead
            case POSTGRESQL:
                return 8160;  // 8KB page (TOAST for large values)
            case ORACLE:
                return 8000;  // default 8KB block, approximate
            default:
                return 8126;
        }
    }

    private int getIndexKeyLimit(DbType dbType) {
        switch (dbType) {
            case MYSQL:
                return 3072;  // InnoDB, 16KB page
            case MSSQL:
                return 900;   // non-clustered index key limit
            case POSTGRESQL:
                return 2712;  // approx: (8KB page) / 3
            case ORACLE:
                return 6000;  // approx: 75% of default 8KB block
            default:
                return 3072;
        }
    }

    private boolean isNonMysqlOffPageType(DbType dbType, String typeName) {
        String tn = typeName.toUpperCase();
        switch (dbType) {
            case ORACLE:
                return tn.equals("CLOB") || tn.equals("NCLOB") || tn.equals("BLOB") || tn.equals("XMLTYPE") || tn.equals("LONG");
            case MSSQL:
                return tn.equals("TEXT") || tn.equals("NTEXT") || tn.equals("IMAGE");
            case POSTGRESQL:
                return tn.equals("TEXT") || tn.equals("JSONB") || tn.equals("JSON");
            default:
                return false;
        }
    }

    private int estimateNonMysqlInlineBytes(DbType dbType, String typeName, int columnSize, int decimalDigits) {
        String tn = typeName.toUpperCase();
        switch (dbType) {
            case ORACLE:
                switch (tn) {
                    case "VARCHAR2":
                        return columnSize + 2;
                    case "NVARCHAR2":
                        return columnSize * 2 + 2;
                    case "CHAR":
                        return columnSize;
                    case "NCHAR":
                        return columnSize * 2;
                    case "NUMBER":
                        return columnSize > 0 ? (int) Math.ceil((columnSize + 1) / 2.0) + 1 : 21;
                    case "FLOAT":
                        return 21;
                    case "DATE":
                        return 7;
                    case "TIMESTAMP":
                        return 11;
                    case "CLOB":
                    case "NCLOB":
                    case "BLOB":
                    case "XMLTYPE":
                        return 36; // LOB locator
                    case "RAW":
                        return columnSize + 2;
                    default:
                        return 0;
                }
            case MSSQL:
                switch (tn) {
                    case "VARCHAR":
                        return columnSize < 0 ? 8000 : columnSize + 2;
                    case "NVARCHAR":
                        return columnSize < 0 ? 8000 : columnSize * 2 + 2;
                    case "CHAR":
                        return columnSize;
                    case "NCHAR":
                        return columnSize * 2;
                    case "TEXT":
                    case "NTEXT":
                    case "IMAGE":
                        return 16;
                    case "INT":
                        return 4;
                    case "BIGINT":
                        return 8;
                    case "SMALLINT":
                        return 2;
                    case "TINYINT":
                        return 1;
                    case "BIT":
                        return 1;
                    case "DECIMAL":
                    case "NUMERIC":
                        return (int) Math.ceil(columnSize / 2.0) + 1;
                    case "FLOAT":
                        return 8;
                    case "REAL":
                        return 4;
                    case "DATE":
                        return 3;
                    case "DATETIME":
                        return 8;
                    case "DATETIME2":
                        return 8;
                    case "SMALLDATETIME":
                        return 4;
                    case "UNIQUEIDENTIFIER":
                        return 16;
                    default:
                        return 0;
                }
            case POSTGRESQL:
                switch (tn) {
                    case "VARCHAR":
                    case "BPCHAR":
                    case "CHAR":
                        return columnSize > 0 ? columnSize + 4 : 4;
                    case "TEXT":
                    case "JSON":
                    case "JSONB":
                        return 20; // TOAST pointer
                    case "INT2":
                        return 2;
                    case "INT4":
                    case "INT":
                    case "INTEGER":
                        return 4;
                    case "INT8":
                    case "BIGINT":
                        return 8;
                    case "FLOAT4":
                    case "REAL":
                        return 4;
                    case "FLOAT8":
                        return 8;
                    case "NUMERIC":
                    case "DECIMAL":
                        return columnSize > 0 ? (int) Math.ceil(columnSize / 2.0) + 4 : 8;
                    case "BOOL":
                    case "BOOLEAN":
                        return 1;
                    case "DATE":
                        return 4;
                    case "TIMESTAMP":
                    case "TIMESTAMPTZ":
                        return 8;
                    case "TIME":
                    case "TIMETZ":
                        return 8;
                    case "UUID":
                        return 16;
                    default:
                        return 0;
                }
            default:
                return 0;
        }
    }

    private int estimateInlineBytes(String dataType, long charMaxLen, int numericPrecision, int numericScale) {
        switch (dataType.toUpperCase()) {
            case "VARCHAR":
                return (int) Math.min(charMaxLen * 4L + 2, 65535);
            case "CHAR":
                return (int) (charMaxLen * 4);
            case "TINYTEXT":
            case "TEXT":
            case "MEDIUMTEXT":
            case "LONGTEXT":
            case "TINYBLOB":
            case "BLOB":
            case "MEDIUMBLOB":
            case "LONGBLOB":
            case "JSON":
                return 20; // off-page pointer in DYNAMIC row format
            case "TINYINT":
                return 1;
            case "SMALLINT":
                return 2;
            case "MEDIUMINT":
                return 3;
            case "INT":
            case "INTEGER":
                return 4;
            case "BIGINT":
                return 8;
            case "FLOAT":
                return 4;
            case "DOUBLE":
            case "REAL":
                return 8;
            case "DECIMAL":
            case "NUMERIC":
                return estimateDecimalBytes(numericPrecision, numericScale);
            case "DATE":
                return 3;
            case "DATETIME":
                return 8;
            case "TIMESTAMP":
                return 4;
            case "TIME":
                return 3;
            case "YEAR":
                return 1;
            case "BIT":
                return (int) Math.ceil(numericPrecision / 8.0);
            case "BINARY":
                return (int) charMaxLen;
            case "VARBINARY":
                return (int) (charMaxLen + 2);
            default:
                return 0;
        }
    }

    private int estimateDecimalBytes(int precision, int scale) {
        return decimalPartBytes(precision - scale) + decimalPartBytes(scale);
    }

    private int decimalPartBytes(int digits) {
        int full = (digits / 9) * 4;
        int rem = digits % 9;
        if (rem == 0) {
            return full;
        }
        if (rem <= 2) {
            return full + 1;
        }
        if (rem <= 4) {
            return full + 2;
        }
        if (rem <= 6) {
            return full + 3;
        }
        return full + 4;
    }

    private void handleGetUsedColumns(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String tableName = request.getParameter("tableName");
        if (tableName == null || tableName.isEmpty() || !VALID_IDENTIFIER.matcher(tableName).matches()) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid table name");
            return;
        }

        AppDefinition appDef = AppUtil.getCurrentAppDefinition();
        if (appDef == null) {
            sendJsonError(response, "No app context found");
            return;
        }

        FormDefinitionDao formDefinitionDao = (FormDefinitionDao) AppUtil.getApplicationContext().getBean("formDefinitionDao");
        FormService formService = (FormService) AppUtil.getApplicationContext().getBean("formService");

        List<FormDefinition> matchingForms = new ArrayList<>();
        Collection<FormDefinition> allTableForms = formDefinitionDao.loadFormDefinitionByTableName(tableName);
        if (allTableForms != null) {
            for (FormDefinition fd : allTableForms) {
                if (fd.getAppDefinition().isPublished()
                        || (fd.getAppDefinition().getAppId().equals(appDef.getAppId())
                        && fd.getAppDefinition().getVersion().equals(appDef.getVersion()))) {
                    matchingForms.add(fd);
                }
            }
        }

        Map<String, JSONArray> usedColumnMap = new LinkedHashMap<>();

        for (FormDefinition formDef : matchingForms) {
            String json = formDef.getJson();
            if (json == null || json.isEmpty()) {
                continue;
            }

            Set<String> formColumns = new HashSet<>();
            try {
                Element form = formService.createElementFromJson(json, false);
                collectElementIds(form, formColumns);
            } catch (Exception e) {
                LogUtil.debug(getClassName(), "Could not parse form " + formDef.getId() + ": " + e.getMessage());
                continue;
            }

            AppDefinition formAppDef = formDef.getAppDefinition();
            JSONObject formRef = new JSONObject();
            formRef.put("formId", formDef.getId());
            formRef.put("formName", formDef.getName() != null ? formDef.getName() : formDef.getId());
            formRef.put("appId", formAppDef != null ? formAppDef.getAppId() : formDef.getAppId());
            formRef.put("appVersion", formAppDef != null ? formAppDef.getVersion() : formDef.getAppVersion());

            for (String col : formColumns) {
                if (col == null || col.isEmpty()) {
                    continue;
                }
                String dbCol = (col.startsWith(FormDataDaoImpl.FORM_PREFIX_COLUMN)
                        ? col
                        : FormDataDaoImpl.FORM_PREFIX_COLUMN + col).toLowerCase();
                if (!usedColumnMap.containsKey(dbCol)) {
                    usedColumnMap.put(dbCol, new JSONArray());
                }
                usedColumnMap.get(dbCol).put(formRef);
            }
        }

        JSONObject usedColumnsObj = new JSONObject();
        for (Map.Entry<String, JSONArray> entry : usedColumnMap.entrySet()) {
            usedColumnsObj.put(entry.getKey(), entry.getValue());
        }

        JSONObject result = new JSONObject();
        result.put("usedColumns", usedColumnsObj);
        result.put("appId", appDef.getId());
        result.put("appVersion", appDef.getVersion());
        response.setContentType("application/json");
        response.getWriter().write(result.toString());
    }

    private void collectElementIds(Element element, Set<String> columnSet) {
        Collection<String> dynamicFields = element.getDynamicFieldNames();
        if (dynamicFields != null && !dynamicFields.isEmpty()) {
            columnSet.addAll(dynamicFields);
        }
        if (!(element instanceof FormContainer) && element.getProperties() != null) {
            String id = element.getPropertyString(FormUtil.PROPERTY_ID);
            if (id != null && !id.isEmpty()) {
                columnSet.add(id);
            }
        }
        if (!(element instanceof AbstractSubForm)) {
            Collection<Element> children = element.getChildren();
            if (children != null) {
                for (Element child : children) {
                    collectElementIds(child, columnSet);
                }
            }
        }
    }

    private void handleSampleColumnData(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String tableName = request.getParameter("tableName");
        String columnName = request.getParameter("column");

        if (!VALID_IDENTIFIER.matcher(tableName).matches()) {
            sendJsonError(response, "Invalid table name");
            return;
        }
        if (!VALID_IDENTIFIER.matcher(columnName).matches()) {
            sendJsonError(response, "Invalid column name");
            return;
        }

        String fullTableName = FormDataDaoImpl.FORM_PREFIX_TABLE_NAME + tableName;
        DataSource ds = (DataSource) AppUtil.getApplicationContext().getBean("setupDataSource");
        Connection con = null;
        JSONArray samples = new JSONArray();

        try {
            con = ds.getConnection();
            DbType dbType = detectDbType(con);
            String quotedTable = quoteIdentifier(fullTableName, dbType);
            String quotedColumn = quoteIdentifier(columnName, dbType);
            String sql = buildSampleQuery(quotedTable, quotedColumn, 10, dbType);

            Statement stmt = con.createStatement();
            ResultSet rs = stmt.executeQuery(sql);
            while (rs.next()) {
                samples.put(rs.getString(1));
            }
            rs.close();
            stmt.close();
        } finally {
            if (con != null) try {
                con.close();
            } catch (Exception ignored) {
            }
        }

        JSONObject result = new JSONObject();
        result.put("samples", samples);
        response.setContentType("application/json");
        response.getWriter().write(result.toString());
    }

    private void handleCheckOrphanedData(HttpServletRequest request, HttpServletResponse response) throws Exception {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = request.getReader().readLine()) != null) {
            sb.append(line);
        }

        JSONObject body = new JSONObject(sb.toString());
        String tableName = body.getString("tableName");
        JSONArray columns = body.getJSONArray("columns");

        if (!VALID_IDENTIFIER.matcher(tableName).matches()) {
            sendJsonError(response, "Invalid table name");
            return;
        }

        String fullTableName = FormDataDaoImpl.FORM_PREFIX_TABLE_NAME + tableName;
        DataSource ds = (DataSource) AppUtil.getApplicationContext().getBean("setupDataSource");
        Connection con = null;

        JSONObject hasData = new JSONObject();
        try {
            con = ds.getConnection();
            DbType dbType = detectDbType(con);
            String quotedTable = quoteIdentifier(fullTableName, dbType);

            for (int i = 0; i < columns.length(); i++) {
                String colName = columns.getString(i);
                if (!VALID_IDENTIFIER.matcher(colName).matches()) {
                    continue;
                }
                String quotedColumn = quoteIdentifier(colName, dbType);
                String sql = buildExistsQuery(quotedTable, quotedColumn, dbType);
                Statement stmt = con.createStatement();
                ResultSet rs = stmt.executeQuery(sql);
                hasData.put(colName, rs.next());
                rs.close();
                stmt.close();
            }
        } finally {
            if (con != null) try {
                con.close();
            } catch (Exception ignored) {
            }
        }

        JSONObject result = new JSONObject();
        result.put("hasData", hasData);
        response.setContentType("application/json");
        response.getWriter().write(result.toString());
    }

    private void sendJsonError(HttpServletResponse response, String message) throws IOException {
        JSONObject result = new JSONObject();
        result.put("success", false);
        result.put("message", message);
        response.setContentType("application/json");
        response.getWriter().write(result.toString());
    }
}
