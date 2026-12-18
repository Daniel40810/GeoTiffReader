-- =====================================================================================
-- GeoTIFF Studio: Erkundung einer Datenbank für GeoRaster (nur lesend)
--
-- In SQL Developer als der Benutzer öffnen, mit dem das Programm arbeiten soll (etwa DB02),
-- und mit F5 (Skript ausführen) laufen lassen. Danach die ganze Skriptausgabe kopieren.
-- Das Skript ändert nichts: Es enthält nur SELECT und einen Block, der Werte ausgibt.
-- Einzelne Fehlermeldungen (fehlende Rechte auf einer Sicht) sind in Ordnung und sagen
-- selbst etwas aus.
-- =====================================================================================

SET SERVEROUTPUT ON SIZE UNLIMITED
SET FEEDBACK OFF
SET PAGESIZE 500
SET LINESIZE 250
SET LONG 200000
SET LONGCHUNKSIZE 200000

PROMPT
PROMPT ===== 1 Datenbank und Sitzung =====
SELECT product, version_full FROM product_component_version;

SELECT SYS_CONTEXT('USERENV', 'SESSION_USER')   AS benutzer,
       SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') AS schema_name,
       SYS_CONTEXT('USERENV', 'CON_NAME')       AS container,
       SYS_CONTEXT('USERENV', 'SERVICE_NAME')   AS dienst
FROM dual;

SELECT parameter, value FROM nls_database_parameters
WHERE parameter IN ('NLS_CHARACTERSET', 'NLS_NCHAR_CHARACTERSET', 'NLS_RDBMS_VERSION');

SELECT parameter, value FROM nls_session_parameters
WHERE parameter IN ('NLS_LANGUAGE', 'NLS_TERRITORY', 'NLS_NUMERIC_CHARACTERS');

SELECT default_tablespace, temporary_tablespace FROM user_users;
SELECT tablespace_name, bytes, max_bytes FROM user_ts_quotas;

PROMPT
PROMPT ===== 2 Rechte, soweit sie hier zaehlen =====
SELECT privilege FROM session_privs
WHERE privilege IN ('CREATE TABLE', 'CREATE SEQUENCE', 'CREATE TRIGGER', 'CREATE PROCEDURE', 'CREATE VIEW',
                    'UNLIMITED TABLESPACE', 'CREATE ANY TABLE', 'SELECT ANY TABLE', 'DROP ANY TABLE')
ORDER BY privilege;
SELECT role FROM session_roles ORDER BY role;

PROMPT
PROMPT ===== 3 Spatial und GeoRaster =====
SELECT SDO_VERSION AS spatial_version FROM dual;

SELECT object_name, object_type, status FROM all_objects
WHERE owner = 'MDSYS'
  AND object_name IN ('SDO_GEOR', 'SDO_GEORASTER', 'SDO_GEOR_UTL', 'SDO_GEOR_ADMIN', 'SDO_GEOR_AUX', 'SDO_RASTER', 'SDO_GEOR_SRS')
ORDER BY object_name, object_type;

SELECT srid, cs_name FROM mdsys.cs_srs
WHERE srid IN (4258, 4326, 8307, 3035, 3857, 25832, 25833, 31467, 32616, 32632)
ORDER BY srid;

PROMPT
PROMPT ===== 4 GeoRaster-Tabellen =====
SELECT table_name, column_name, rdt_table_name, raster_id, metadata_column_name
FROM user_sdo_geor_sysdata
ORDER BY table_name, raster_id;

SELECT owner, table_name, column_name, rdt_table_name, COUNT(*) AS anzahl
FROM all_sdo_geor_sysdata
GROUP BY owner, table_name, column_name, rdt_table_name
ORDER BY owner, table_name;

PROMPT
PROMPT ===== 5 Aufbau dieser Tabellen =====
SELECT table_name, column_name, data_type, data_type_owner, data_length, nullable
FROM user_tab_columns
WHERE table_name IN (SELECT table_name FROM user_sdo_geor_sysdata
                     UNION SELECT rdt_table_name FROM user_sdo_geor_sysdata)
ORDER BY table_name, column_id;

SELECT table_name, trigger_name, trigger_type, triggering_event, status
FROM user_triggers
WHERE table_name IN (SELECT table_name FROM user_sdo_geor_sysdata)
ORDER BY table_name, trigger_name;

SELECT table_name, column_name, securefile, compression, deduplication, in_row, chunk
FROM user_lobs
WHERE table_name IN (SELECT rdt_table_name FROM user_sdo_geor_sysdata);

SELECT constraint_name, table_name, constraint_type, status
FROM user_constraints
WHERE table_name IN (SELECT table_name FROM user_sdo_geor_sysdata
                     UNION SELECT rdt_table_name FROM user_sdo_geor_sysdata)
  AND constraint_type IN ('P', 'U', 'R')
ORDER BY table_name;

SELECT sequence_name, last_number FROM user_sequences ORDER BY sequence_name;

SELECT object_name, object_type, status FROM user_objects
WHERE object_name IN ('STS', 'STS_IMPORT')
ORDER BY object_name;

PROMPT
PROMPT ===== 6 Jedes GeoRaster (hoechstens 20), Metadaten des ersten je Tabelle =====
DECLARE
    TYPE t_cursor IS REF CURSOR;
    c          t_cursor;
    gr         SDO_GEORASTER;
    shown      PLS_INTEGER := 0;
    last_table VARCHAR2(128) := '-';
    lvl        NUMBER;
    cnt        NUMBER;
    total      NUMBER;
    bands      NUMBER;
    rows_max   NUMBER;
    cols_max   NUMBER;
    b_nr       NUMBER;
    r_nr       NUMBER;
    c_nr       NUMBER;
    len        NUMBER;
    head       VARCHAR2(100);
    wkt        VARCHAR2(400);
    m_srid     NUMBER;

    PROCEDURE say(t VARCHAR2) IS
    BEGIN
        DBMS_OUTPUT.put_line(t);
    END;

    FUNCTION nums(a SDO_NUMBER_ARRAY) RETURN VARCHAR2 IS
        s VARCHAR2(1000);
    BEGIN
        IF a IS NULL THEN
            RETURN '-';
        END IF;
        FOR i IN 1 .. a.COUNT LOOP
            s := s || CASE WHEN i > 1 THEN ' | ' END || TO_CHAR(a(i));
        END LOOP;
        RETURN s;
    END;

    FUNCTION ranges(a SDO_RANGE_ARRAY) RETURN VARCHAR2 IS
        s VARCHAR2(1000);
    BEGIN
        IF a IS NULL OR a.COUNT = 0 THEN
            RETURN 'keiner';
        END IF;
        FOR i IN 1 .. a.COUNT LOOP
            s := s || CASE WHEN i > 1 THEN ', ' END || TO_CHAR(a(i).lb)
                   || CASE WHEN a(i).ub IS NOT NULL AND a(i).ub <> a(i).lb THEN ' bis ' || TO_CHAR(a(i).ub) END;
        END LOOP;
        RETURN s;
    END;

    -- Gibt einen CLOB zeilenweise aus, lange Zeilen in Stücken zu 4000 Zeichen
    PROCEDURE clob_out(x CLOB) IS
        pos  PLS_INTEGER := 1;
        total_len PLS_INTEGER := DBMS_LOB.getlength(x);
        nl   PLS_INTEGER;
        take PLS_INTEGER;
    BEGIN
        WHILE pos <= total_len LOOP
            nl := DBMS_LOB.instr(x, CHR(10), pos);
            IF nl = 0 OR nl - pos > 4000 THEN
                take := LEAST(4000, total_len - pos + 1);
            ELSE
                take := nl - pos;
            END IF;
            IF take > 0 THEN
                DBMS_OUTPUT.put_line(DBMS_LOB.substr(x, take, pos));
            ELSE
                DBMS_OUTPUT.put_line(' ');
            END IF;
            pos := pos + take;
            IF nl = pos THEN
                pos := pos + 1;
            END IF;
        END LOOP;
    END;
BEGIN
    FOR r IN (SELECT table_name, column_name, rdt_table_name, raster_id
              FROM user_sdo_geor_sysdata ORDER BY table_name, raster_id) LOOP
        shown := shown + 1;
        EXIT WHEN shown > 20;
        say(' ');
        say('--- ' || r.table_name || '.' || r.column_name || ', RDT ' || r.rdt_table_name || ', RASTER_ID ' || r.raster_id);
        gr := NULL;
        BEGIN
            OPEN c FOR 'SELECT t.' || DBMS_ASSERT.simple_sql_name(r.column_name)
                    || ' FROM ' || DBMS_ASSERT.simple_sql_name(r.table_name) || ' t'
                    || ' WHERE t.' || r.column_name || '.rasterDataTable = :1 AND t.' || r.column_name || '.rasterID = :2'
                USING r.rdt_table_name, r.raster_id;
            FETCH c INTO gr;
            IF c%NOTFOUND THEN
                gr := NULL;
            END IF;
            CLOSE c;
        EXCEPTION
            WHEN OTHERS THEN
                say('  nicht lesbar: ' || SQLERRM);
                gr := NULL;
        END;
        IF gr IS NULL THEN
            say('  kein GeoRaster-Objekt gefunden');
        ELSE
        BEGIN say('  rasterType       ' || gr.rasterType); EXCEPTION WHEN OTHERS THEN say('  rasterType: ' || SQLERRM); END;
        BEGIN say('  Groesse (Z|S)    ' || nums(SDO_GEOR.getSpatialDimSizes(gr))); EXCEPTION WHEN OTHERS THEN say('  Groesse: ' || SQLERRM); END;
        BEGIN say('  Baender          ' || SDO_GEOR.getBandDimSize(gr)); EXCEPTION WHEN OTHERS THEN say('  Baender: ' || SQLERRM); END;
        BEGIN say('  Zelltiefe        ' || TO_CHAR(SDO_GEOR.getCellDepth(gr))); EXCEPTION WHEN OTHERS THEN say('  Zelltiefe: ' || SQLERRM); END;
        BEGIN say('  Bloecke          ' || nums(SDO_GEOR.getBlockSize(gr))); EXCEPTION WHEN OTHERS THEN say('  Bloecke: ' || SQLERRM); END;
        BEGIN say('  Verschachtelung  ' || SDO_GEOR.getInterleavingType(gr)); EXCEPTION WHEN OTHERS THEN say('  Verschachtelung: ' || SQLERRM); END;
        BEGIN say('  Kompression      ' || SDO_GEOR.getCompressionType(gr)); EXCEPTION WHEN OTHERS THEN say('  Kompression: ' || SQLERRM); END;
        BEGIN say('  Pyramide         ' || SDO_GEOR.getPyramidType(gr) || ', bis Stufe ' || SDO_GEOR.getPyramidMaxLevel(gr));
        EXCEPTION WHEN OTHERS THEN say('  Pyramide: ' || SQLERRM); END;
        BEGIN say('  Lage             ' || SDO_GEOR.isSpatialReferenced(gr) || ', SRID ' || SDO_GEOR.getModelSRID(gr)
                  || ', Ausdehnung SRID ' || gr.spatialExtent.sdo_srid);
        EXCEPTION WHEN OTHERS THEN say('  Lage: ' || SQLERRM); END;
        BEGIN say('  Zelle oben links ' || nums(SDO_GEOR.getULTCoordinate(gr))); EXCEPTION WHEN OTHERS THEN say('  Zelle oben links: ' || SQLERRM); END;
        BEGIN say('  Aufloesung       ' || nums(SDO_GEOR.getSpatialResolutions(gr))); EXCEPTION WHEN OTHERS THEN say('  Aufloesung: ' || SQLERRM); END;
        BEGIN say('  NoData           ' || ranges(SDO_GEOR.getNODATA(gr, 0))); EXCEPTION WHEN OTHERS THEN say('  NoData: ' || SQLERRM); END;
        BEGIN say('  Gueltig          ' || SDO_GEOR.validateGeoRaster(gr)); EXCEPTION WHEN OTHERS THEN say('  Gueltig: ' || SQLERRM); END;

        -- Blöcke in der Rasterdatentabelle je Pyramidenstufe
        BEGIN
            OPEN c FOR 'SELECT pyramidLevel, COUNT(*), SUM(DBMS_LOB.getlength(rasterBlock)), MAX(bandBlockNumber), MAX(rowBlockNumber),'
                    || ' MAX(columnBlockNumber) FROM ' || DBMS_ASSERT.simple_sql_name(r.rdt_table_name)
                    || ' WHERE rasterID = :1 GROUP BY pyramidLevel ORDER BY pyramidLevel'
                USING r.raster_id;
            LOOP
                FETCH c INTO lvl, cnt, total, bands, rows_max, cols_max;
                EXIT WHEN c%NOTFOUND;
                say('  Stufe ' || lvl || ': ' || cnt || ' Bloecke, ' || total || ' Bytes, groesste Nummern Band ' || bands
                    || ', Zeile ' || rows_max || ', Spalte ' || cols_max);
            END LOOP;
            CLOSE c;
        EXCEPTION
            WHEN OTHERS THEN
                say('  Bloecke nicht lesbar: ' || SQLERRM);
        END;

        -- Die ersten drei Blöcke: Anfang der Bytes und Umriss
        BEGIN
            OPEN c FOR 'SELECT b.pyramidLevel, b.bandBlockNumber, b.rowBlockNumber, b.columnBlockNumber, DBMS_LOB.getlength(b.rasterBlock),'
                    || ' RAWTOHEX(DBMS_LOB.substr(b.rasterBlock, 24, 1)), DBMS_LOB.substr(SDO_UTIL.to_wktgeometry(b.blockMBR), 300, 1),'
                    || ' b.blockMBR.sdo_srid FROM ' || DBMS_ASSERT.simple_sql_name(r.rdt_table_name) || ' b'
                    || ' WHERE b.rasterID = :1 ORDER BY 1, 2, 3, 4 FETCH FIRST 3 ROWS ONLY'
                USING r.raster_id;
            LOOP
                FETCH c INTO lvl, b_nr, r_nr, c_nr, len, head, wkt, m_srid;
                EXIT WHEN c%NOTFOUND;
                say('  Block ' || lvl || '/' || b_nr || '/' || r_nr || '/' || c_nr || ': ' || len || ' Bytes, Anfang ' || head);
                say('      Umriss ' || wkt || ', SRID ' || NVL(TO_CHAR(m_srid), '-'));
            END LOOP;
            CLOSE c;
        EXCEPTION
            WHEN OTHERS THEN
                say('  Blockinhalt nicht lesbar: ' || SQLERRM);
        END;

        IF r.table_name <> last_table THEN
            last_table := r.table_name;
            say('  Metadaten:');
            BEGIN
                clob_out(gr.metadata.getClobVal());
            EXCEPTION
                WHEN OTHERS THEN
                    say('  Metadaten nicht lesbar: ' || SQLERRM);
            END;
        END IF;
        END IF;
    END LOOP;
    IF shown = 0 THEN
        say('Keine GeoRaster in diesem Schema.');
    END IF;
END;
/

PROMPT
PROMPT ===== 7 Paletten =====
SELECT COUNT(*) AS paletten FROM color_admin.ca_palette_v;

PROMPT
PROMPT ===== Ende der Erkundung =====
