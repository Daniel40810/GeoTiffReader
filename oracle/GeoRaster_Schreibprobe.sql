-- =====================================================================================
-- GeoTIFF Studio: Schreibprobe für GeoRaster
--
-- Probiert die Schritte aus, mit denen das Programm ein GeoRaster anlegt, beschreibt und
-- wieder liest, und zeigt, was Oracle dabei ablegt. Gearbeitet wird nur in eigenen
-- Prüftabellen GTS_PRUEF_R, GTS_PRUEF_R_RDT und der Sequence GTS_PRUEF_R_SEQ; am Ende werden
-- sie wieder entfernt. Andere Tabellen bleiben unberührt.
--
-- In SQL Developer oder Oracle_Developer als DB02 mit F5 ausführen und die Ausgabe schicken.
-- Jeder Schritt meldet „ok“ oder seinen Fehler; ein Fehler hält die übrigen nicht auf.
-- =====================================================================================

SET SERVEROUTPUT ON SIZE UNLIMITED

DECLARE
    TYPE t_cursor IS REF CURSOR;
    gr      SDO_GEORASTER;
    gd      SDO_GEORASTER;
    id_a    NUMBER;
    id_b    NUMBER;
    id_c    NUMBER;
    id_d    NUMBER;
    hex     VARCHAR2(32767);
    v       NUMBER;
    rr      NUMBER;
    cc      NUMBER;
    written NUMBER := 0;
    geom    SDO_GEOMETRY;

    PROCEDURE say(t VARCHAR2) IS
    BEGIN
        DBMS_OUTPUT.put_line(t);
    END;

    PROCEDURE ddl(stmt VARCHAR2) IS
    BEGIN
        EXECUTE IMMEDIATE stmt;
        say('  ok     ' || SUBSTR(stmt, 1, 90));
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER ' || SUBSTR(stmt, 1, 90) || ' -> ' || SQLERRM);
    END;

    PROCEDURE quiet(stmt VARCHAR2) IS
    BEGIN
        EXECUTE IMMEDIATE stmt;
    EXCEPTION
        WHEN OTHERS THEN
            NULL;
    END;

    FUNCTION nums(a SDO_NUMBER_ARRAY) RETURN VARCHAR2 IS
        s VARCHAR2(2000);
    BEGIN
        IF a IS NULL THEN
            RETURN '-';
        END IF;
        FOR i IN 1 .. a.COUNT LOOP
            s := s || CASE WHEN i > 1 THEN ' | ' END || TO_CHAR(a(i), 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''');
        END LOOP;
        RETURN s;
    END;

    FUNCTION ranges(a SDO_RANGE_ARRAY) RETURN VARCHAR2 IS
        s VARCHAR2(2000);
    BEGIN
        IF a IS NULL OR a.COUNT = 0 THEN
            RETURN 'keiner';
        END IF;
        FOR i IN 1 .. a.COUNT LOOP
            s := s || CASE WHEN i > 1 THEN ', ' END || TO_CHAR(a(i).lb, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''')
                   || CASE WHEN a(i).ub IS NOT NULL AND a(i).ub <> a(i).lb
                           THEN ' bis ' || TO_CHAR(a(i).ub, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''') END;
        END LOOP;
        RETURN s;
    END;

    PROCEDURE clob_out(x CLOB) IS
        pos       PLS_INTEGER := 1;
        total_len PLS_INTEGER := NVL(DBMS_LOB.getlength(x), 0);
        nl        PLS_INTEGER;
        take      PLS_INTEGER;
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

    -- Ruft einen Befehl mit dem GeoRaster als :1 auf; dynamisch, damit ein unbekannter Befehl nur diesen Schritt trifft
    PROCEDURE call(title VARCHAR2, plsql VARCHAR2, g IN OUT SDO_GEORASTER) IS
    BEGIN
        EXECUTE IMMEDIATE 'BEGIN ' || plsql || ' END;' USING IN OUT g;
        say('  ok     ' || title);
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER ' || title || ': ' || SQLERRM);
    END;

    FUNCTION txt(expr VARCHAR2, g SDO_GEORASTER) RETURN VARCHAR2 IS
        r VARCHAR2(4000);
    BEGIN
        EXECUTE IMMEDIATE 'BEGIN :r := ' || expr || '; END;' USING OUT r, IN g;
        RETURN r;
    EXCEPTION
        WHEN OTHERS THEN
            RETURN 'FEHLER ' || SQLERRM;
    END;

    FUNCTION list(expr VARCHAR2, g SDO_GEORASTER) RETURN VARCHAR2 IS
        r SDO_NUMBER_ARRAY;
    BEGIN
        EXECUTE IMMEDIATE 'BEGIN :r := ' || expr || '; END;' USING OUT r, IN g;
        RETURN nums(r);
    EXCEPTION
        WHEN OTHERS THEN
            RETURN 'FEHLER ' || SQLERRM;
    END;

    FUNCTION place(expr VARCHAR2, g SDO_GEORASTER) RETURN VARCHAR2 IS
        r SDO_GEOMETRY;
    BEGIN
        EXECUTE IMMEDIATE 'BEGIN :r := ' || expr || '; END;' USING OUT r, IN g;
        IF r IS NULL THEN
            RETURN '-';
        END IF;
        RETURN DBMS_LOB.substr(SDO_UTIL.to_wktgeometry(r), 400, 1) || ' (SRID ' || NVL(TO_CHAR(r.sdo_srid), '-') || ')';
    EXCEPTION
        WHEN OTHERS THEN
            RETURN 'FEHLER ' || SQLERRM;
    END;

    FUNCTION nodata(expr VARCHAR2, g SDO_GEORASTER) RETURN VARCHAR2 IS
        r SDO_RANGE_ARRAY;
    BEGIN
        EXECUTE IMMEDIATE 'BEGIN :r := ' || expr || '; END;' USING OUT r, IN g;
        RETURN ranges(r);
    EXCEPTION
        WHEN OTHERS THEN
            RETURN 'FEHLER ' || SQLERRM;
    END;

    FUNCTION fresh(name VARCHAR2) RETURN NUMBER IS
        i NUMBER;
    BEGIN
        EXECUTE IMMEDIATE 'INSERT INTO GTS_PRUEF_R (name, raster) VALUES (:1, SDO_GEOR.init(''GTS_PRUEF_R_RDT'')) RETURNING id INTO :2'
            USING name RETURNING INTO i;
        RETURN i;
    END;

    FUNCTION load(i NUMBER) RETURN SDO_GEORASTER IS
        g SDO_GEORASTER;
    BEGIN
        EXECUTE IMMEDIATE 'SELECT raster FROM GTS_PRUEF_R WHERE id = :1 FOR UPDATE' INTO g USING i;
        RETURN g;
    END;

    PROCEDURE store(i NUMBER, g SDO_GEORASTER) IS
    BEGIN
        EXECUTE IMMEDIATE 'UPDATE GTS_PRUEF_R SET raster = :1 WHERE id = :2' USING g, i;
    END;

    -- Blöcke je Stufe, dazu der erste und der letzte Block jeder Stufe
    PROCEDURE blocks(g SDO_GEORASTER) IS
        c   t_cursor;
        lvl NUMBER;
        cnt NUMBER;
        tot NUMBER;
        mn  NUMBER;
        mx  NUMBER;
        b   NUMBER;
        r   NUMBER;
        k   NUMBER;
        len NUMBER;
        hd  VARCHAR2(200);
        wkt VARCHAR2(400);
    BEGIN
        OPEN c FOR 'SELECT pyramidLevel, COUNT(*), SUM(NVL(DBMS_LOB.getlength(rasterBlock), -1)), MIN(NVL(DBMS_LOB.getlength(rasterBlock), -1)),'
                || ' MAX(NVL(DBMS_LOB.getlength(rasterBlock), -1)) FROM GTS_PRUEF_R_RDT WHERE rasterID = :1 GROUP BY pyramidLevel ORDER BY 1'
            USING g.rasterID;
        LOOP
            FETCH c INTO lvl, cnt, tot, mn, mx;
            EXIT WHEN c%NOTFOUND;
            say('    Stufe ' || lvl || ': ' || cnt || ' Bloecke, zusammen ' || tot || ' Bytes, je ' || mn || ' bis ' || mx);
        END LOOP;
        CLOSE c;
        OPEN c FOR 'SELECT pyramidLevel, bandBlockNumber, rowBlockNumber, columnBlockNumber, NVL(DBMS_LOB.getlength(rasterBlock), -1),'
                || ' RAWTOHEX(DBMS_LOB.substr(rasterBlock, 40, 1)), DBMS_LOB.substr(SDO_UTIL.to_wktgeometry(blockMBR), 300, 1)'
                || ' FROM (SELECT t.*, ROW_NUMBER() OVER (PARTITION BY pyramidLevel ORDER BY bandBlockNumber, rowBlockNumber, columnBlockNumber) a,'
                || ' ROW_NUMBER() OVER (PARTITION BY pyramidLevel ORDER BY bandBlockNumber DESC, rowBlockNumber DESC, columnBlockNumber DESC) z'
                || ' FROM GTS_PRUEF_R_RDT t WHERE rasterID = :1) WHERE a = 1 OR z = 1 ORDER BY 1, 2, 3, 4'
            USING g.rasterID;
        LOOP
            FETCH c INTO lvl, b, r, k, len, hd, wkt;
            EXIT WHEN c%NOTFOUND;
            say('    Block ' || lvl || '/' || b || '/' || r || '/' || k || ': ' || len || ' Bytes, Anfang ' || NVL(hd, '-'));
            say('          Umriss ' || NVL(wkt, '-'));
        END LOOP;
        CLOSE c;
    EXCEPTION
        WHEN OTHERS THEN
            say('    Bloecke nicht lesbar: ' || SQLERRM);
    END;

    FUNCTION shape(x SDO_GEOMETRY) RETURN VARCHAR2 IS
    BEGIN
        IF x IS NULL THEN
            RETURN '-';
        END IF;
        RETURN DBMS_LOB.substr(SDO_UTIL.to_wktgeometry(x), 400, 1) || ' (SRID ' || NVL(TO_CHAR(x.sdo_srid), '-') || ')';
    EXCEPTION
        WHEN OTHERS THEN
            RETURN 'FEHLER ' || SQLERRM;
    END;

    PROCEDURE report(title VARCHAR2, g SDO_GEORASTER) IS
    BEGIN
        say(' ');
        say('--- ' || title || ' (rasterID ' || g.rasterID || ')');
        say('    gueltig            ' || txt('SDO_GEOR.validateGeoRaster(:g)', g));
        say('    Blockumrisse       ' || txt('SDO_GEOR.validateBlockMBR(:g)', g));
        say('    Groesse            ' || list('SDO_GEOR.getSpatialDimSizes(:g)', g) || ', Baender ' || txt('SDO_GEOR.getBandDimSize(:g)', g));
        say('    Zelltiefe          ' || txt('SDO_GEOR.getCellDepth(:g)', g) || ', Bloecke ' || list('SDO_GEOR.getBlockSize(:g)', g)
            || ', ' || txt('SDO_GEOR.getInterleavingType(:g)', g) || ', ' || txt('SDO_GEOR.getCompressionType(:g)', g));
        say('    Pyramide           ' || txt('SDO_GEOR.getPyramidType(:g)', g) || ' bis ' || txt('SDO_GEOR.getPyramidMaxLevel(:g)', g));
        say('    SRID               ' || txt('SDO_GEOR.getModelSRID(:g)', g) || ', Ausdehnung ' || shape(g.spatialExtent));
        say('    NoData Objekt      ' || nodata('SDO_GEOR.getNODATA(:g, 0)', g) || ', Band 1 ' || nodata('SDO_GEOR.getNODATA(:g, 1)', g));
        say('    Name Band 1        ' || txt('SDO_GEOR.getLayerID(:g, 1)', g));
        say('    Skalierung Band 1  ' || list('SDO_GEOR.getScaling(:g, 1)', g));
        say('    Standardfarben     ' || txt('SDO_GEOR.getDefaultRed(:g)', g) || ' ' || txt('SDO_GEOR.getDefaultGreen(:g)', g) || ' '
            || txt('SDO_GEOR.getDefaultBlue(:g)', g));
        blocks(g);
    END;
BEGIN
    say('===== 0 Reste eines frueheren Laufs entfernen');
    quiet('DROP TABLE GTS_PRUEF_R PURGE');
    quiet('DROP TABLE GTS_PRUEF_R_RDT PURGE');
    quiet('DROP SEQUENCE GTS_PRUEF_R_SEQ');
    say('  erledigt');

    say('===== 1 Tabellen, Sequence und Trigger');
    ddl('CREATE TABLE GTS_PRUEF_R (id NUMBER PRIMARY KEY, name VARCHAR2(100), raster SDO_GEORASTER)');
    ddl('CREATE TABLE GTS_PRUEF_R_RDT OF SDO_RASTER (PRIMARY KEY (rasterID, pyramidLevel, bandBlockNumber, rowBlockNumber,'
        || ' columnBlockNumber)) LOB (rasterBlock) STORE AS SECUREFILE (NOCACHE NOLOGGING)');
    ddl('CREATE SEQUENCE GTS_PRUEF_R_SEQ');
    ddl('CREATE OR REPLACE TRIGGER GTS_PRUEF_R_BI BEFORE INSERT ON GTS_PRUEF_R FOR EACH ROW WHEN (new.id IS NULL)'
        || ' BEGIN :new.id := GTS_PRUEF_R_SEQ.NEXTVAL; END;');
    FOR t IN (SELECT trigger_name, triggering_event FROM user_triggers WHERE table_name = 'GTS_PRUEF_R' ORDER BY trigger_name) LOOP
        say('  Trigger ' || t.trigger_name || ' (' || t.triggering_event || ')');
    END LOOP;
    SELECT COUNT(*) INTO v FROM user_triggers WHERE table_name = 'GTS_PRUEF_R' AND trigger_name LIKE 'GRDMLTR%';
    IF v = 0 THEN
        say('  kein GeoRaster-Trigger von selbst; lege ihn an');
        BEGIN
            EXECUTE IMMEDIATE 'BEGIN SDO_GEOR_UTL.createDMLTrigger(''GTS_PRUEF_R'', ''RASTER''); END;';
            say('  ok     SDO_GEOR_UTL.createDMLTrigger');
        EXCEPTION
            WHEN OTHERS THEN
                say('  FEHLER SDO_GEOR_UTL.createDMLTrigger: ' || SQLERRM);
        END;
    END IF;

    say('===== 2 Raster A: 20 x 30 Zellen, 2 Baender, 16 Bit mit Vorzeichen, Bloecke 8 x 8, Bloecke selbst geschrieben');
    BEGIN
        id_a := fresh('A');
        gr := load(id_a);
        say('  ID ' || id_a || ', rasterID ' || gr.rasterID || ', RDT ' || gr.rasterDataTable);
        call('createTemplate ohne Bloecke', 'SDO_GEOR.createTemplate(:1, 21001,'
             || ' ''dimSize=(20,30,2) cellDepth=16BIT_S interleaving=BSQ blocking=TRUE blockSize=(8,8,1) compression=NONE'');', gr);
        store(id_a, gr);
        -- Werte: Band 0 = Zeile * 30 + Spalte, Band 1 = -(1000 + Zeile * 30 + Spalte); big-endian, aufgefüllt mit 0
        FOR b IN 0 .. 1 LOOP
            FOR rb IN 0 .. 2 LOOP
                FOR cb IN 0 .. 3 LOOP
                    hex := NULL;
                    FOR r IN 0 .. 7 LOOP
                        FOR c IN 0 .. 7 LOOP
                            rr := rb * 8 + r;
                            cc := cb * 8 + c;
                            IF rr < 20 AND cc < 30 THEN
                                v := CASE b WHEN 0 THEN rr * 30 + cc ELSE -(1000 + rr * 30 + cc) END;
                            ELSE
                                v := 0;
                            END IF;
                            hex := hex || TO_CHAR(MOD(v + 65536, 65536), 'FM0XXX');
                        END LOOP;
                    END LOOP;
                    EXECUTE IMMEDIATE 'INSERT INTO GTS_PRUEF_R_RDT (rasterID, pyramidLevel, bandBlockNumber, rowBlockNumber, columnBlockNumber,'
                        || ' blockMBR, rasterBlock) VALUES (:1, 0, :2, :3, :4, SDO_GEOMETRY(2003, NULL, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 3),'
                        || ' SDO_ORDINATE_ARRAY(:5, :6, :7, :8)), TO_BLOB(HEXTORAW(:9)))'
                        USING gr.rasterID, b, rb, cb, rb * 8, cb * 8, rb * 8 + 7, cb * 8 + 7, hex;
                    written := written + 1;
                END LOOP;
            END LOOP;
        END LOOP;
        say('  ok     ' || written || ' Bloecke geschrieben');
        gr := load(id_a);
        call('georeference UPPERLEFT, x = 10 * Spalte + 560000, y = -10 * Zeile + 5930000, SRID 25832',
             'SDO_GEOR.georeference(:1, 25832, 1, SDO_NUMBER_ARRAY(10, 0, 560000), SDO_NUMBER_ARRAY(0, -10, 5930000));', gr);
        call('setNODATA Objekt -32768', 'SDO_GEOR.setNODATA(:1, 0, -32768);', gr);
        call('setNODATA Band 2 = -1599', 'SDO_GEOR.setNODATA(:1, 2, -1599);', gr);
        call('setLayerID Band 1', 'SDO_GEOR.setLayerID(:1, 1, ''Höhe über NN'');', gr);
        call('setScaling Band 1', 'SDO_GEOR.setScaling(:1, 1, SDO_NUMBER_ARRAY(5, 0.5, 1, 0));', gr);
        call('setDefaultRed/Green/Blue', 'SDO_GEOR.setDefaultRed(:1, 1); SDO_GEOR.setDefaultGreen(:1, 2); SDO_GEOR.setDefaultBlue(:1, 2);', gr);
        call('setSourceInfo', 'SDO_GEOR.setSourceInfo(:1, ''GeoTIFF Studio Schreibprobe'');', gr);
        BEGIN
            EXECUTE IMMEDIATE 'BEGIN :r := SDO_GEOR.generateSpatialExtent(:g); END;' USING OUT geom, IN gr;
            gr.spatialExtent := geom;
            say('  ok     generateSpatialExtent');
        EXCEPTION
            WHEN OTHERS THEN
                say('  FEHLER generateSpatialExtent: ' || SQLERRM);
        END;
        store(id_a, gr);
        gr := load(id_a);
        call('generatePyramid AVERAGE4 nodata=TRUE', 'SDO_GEOR.generatePyramid(:1, ''resampling=AVERAGE4 nodata=TRUE'');', gr);
        hex := txt('SDO_GEOR.getPyramidMaxLevel(:g)', gr);
        IF hex IS NULL OR hex = '0' OR hex LIKE 'FEHLER%' THEN
            call('generatePyramid AVERAGE4', 'SDO_GEOR.generatePyramid(:1, ''resampling=AVERAGE4'');', gr);
        END IF;
        store(id_a, gr);
        COMMIT;
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Raster A: ' || SQLERRM);
            ROLLBACK;
    END;

    say('===== 3 Raster B: dieselbe Vorlage, Bloecke von Oracle angelegt');
    BEGIN
        id_b := fresh('B');
        gd := load(id_b);
        call('createTemplate mit initRDTEntry', 'SDO_GEOR.createTemplate(:1, 21001,'
             || ' ''dimSize=(20,30,2) cellDepth=16BIT_S interleaving=BSQ blocking=TRUE blockSize=(8,8,1) compression=NONE'', NULL, NULL, ''TRUE'');', gd);
        store(id_b, gd);
        COMMIT;
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Raster B: ' || SQLERRM);
            ROLLBACK;
    END;

    say('===== 4 Raster C: 4 x 4 Zellen, 8 Bit, Farbtabelle');
    BEGIN
        id_c := fresh('C');
        gd := load(id_c);
        call('createTemplate', 'SDO_GEOR.createTemplate(:1, 20001,'
             || ' ''dimSize=(4,4) cellDepth=8BIT_U interleaving=BSQ blocking=TRUE blockSize=(4,4) compression=NONE'');', gd);
        call('setColorMap Ebene 1', 'SDO_GEOR.setColorMap(:1, 1, SDO_GEOR_COLORMAP(SDO_NUMBER_ARRAY(0, 1, 2), SDO_NUMBER_ARRAY(255, 0, 0),'
             || ' SDO_NUMBER_ARRAY(0, 128, 0), SDO_NUMBER_ARRAY(0, 0, 255), SDO_NUMBER_ARRAY(255, 255, 255)));', gd);
        call('setColorMap Ebene 0', 'SDO_GEOR.setColorMap(:1, 0, SDO_GEOR_COLORMAP(SDO_NUMBER_ARRAY(0, 1, 2), SDO_NUMBER_ARRAY(255, 0, 0),'
             || ' SDO_NUMBER_ARRAY(0, 128, 0), SDO_NUMBER_ARRAY(0, 0, 255), SDO_NUMBER_ARRAY(255, 255, 255)));', gd);
        store(id_c, gd);
        COMMIT;
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Raster C: ' || SQLERRM);
            ROLLBACK;
    END;

    say('===== 5 Raster D: Kopie von A, von Oracle mit DEFLATE gepackt');
    BEGIN
        id_d := fresh('D');
        gd := load(id_d);
        EXECUTE IMMEDIATE 'SELECT raster FROM GTS_PRUEF_R WHERE id = :1' INTO gr USING id_a;
        BEGIN
            EXECUTE IMMEDIATE 'BEGIN SDO_GEOR.changeFormatCopy(:1, ''compression=DEFLATE'', :2); END;' USING IN gr, IN OUT gd;
            say('  ok     changeFormatCopy compression=DEFLATE');
        EXCEPTION
            WHEN OTHERS THEN
                say('  FEHLER changeFormatCopy: ' || SQLERRM);
        END;
        store(id_d, gd);
        COMMIT;
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Raster D: ' || SQLERRM);
            ROLLBACK;
    END;

    say('===== 6 Was Oracle abgelegt hat');
    FOR s IN (SELECT table_name, column_name, rdt_table_name, raster_id FROM user_sdo_geor_sysdata WHERE table_name = 'GTS_PRUEF_R' ORDER BY raster_id) LOOP
        say('  registriert: ' || s.table_name || '.' || s.column_name || ' -> ' || s.rdt_table_name || ' / ' || s.raster_id);
    END LOOP;
    BEGIN
        EXECUTE IMMEDIATE 'SELECT raster FROM GTS_PRUEF_R WHERE id = :1' INTO gr USING id_a;
        report('A', gr);
        say('    Wert 5/7 Band 0    ' || list('SDO_GEOR.getCellValue(:g, 0, 5, 7, ''0'')', gr) || '   (Soll 157)');
        say('    Wert 5/7 Band 1    ' || list('SDO_GEOR.getCellValue(:g, 0, 5, 7, ''1'')', gr) || '   (Soll -1157)');
        say('    Wert 19/29 Band 0  ' || list('SDO_GEOR.getCellValue(:g, 0, 19, 29, ''0'')', gr) || '   (Soll 599)');
        say('    Wert 0/8 Band 0    ' || list('SDO_GEOR.getCellValue(:g, 0, 0, 8, ''0'')', gr) || '   (Soll 8)');
        say('    Stufe 1, 2/3       ' || list('SDO_GEOR.getCellValue(:g, 1, 2, 3, ''0'')', gr) || '   (Mittel von 126, 127, 156, 157 = 141,5)');
        say('    Stufe 1, 9/14      ' || list('SDO_GEOR.getCellValue(:g, 1, 9, 14, ''0'')', gr));
        say('    Ort Zelle 0/0      ' || place('SDO_GEOR.getModelCoordinate(:g, 0, SDO_NUMBER_ARRAY(0, 0))', gr));
        say('    Ort Zelle 0/1      ' || place('SDO_GEOR.getModelCoordinate(:g, 0, SDO_NUMBER_ARRAY(0, 1))', gr));
        say('    Ort Zelle 1/0      ' || place('SDO_GEOR.getModelCoordinate(:g, 0, SDO_NUMBER_ARRAY(1, 0))', gr));
        say('    Ort Zelle 20/30    ' || place('SDO_GEOR.getModelCoordinate(:g, 0, SDO_NUMBER_ARRAY(20, 30))', gr));
        say('    Zelle von 560015/5929985 ' || list('SDO_GEOR.getCellCoordinate(:g, 0, SDO_GEOMETRY(2001, 25832, SDO_POINT_TYPE(560015, 5929985, NULL), NULL, NULL))', gr));
        say('    Metadaten:');
        clob_out(gr.metadata.getClobVal());
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Bericht A: ' || SQLERRM);
    END;
    BEGIN
        EXECUTE IMMEDIATE 'SELECT raster FROM GTS_PRUEF_R WHERE id = :1' INTO gr USING id_b;
        report('B', gr);
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Bericht B: ' || SQLERRM);
    END;
    BEGIN
        EXECUTE IMMEDIATE 'SELECT raster FROM GTS_PRUEF_R WHERE id = :1' INTO gr USING id_c;
        report('C', gr);
        say('    Metadaten:');
        clob_out(gr.metadata.getClobVal());
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Bericht C: ' || SQLERRM);
    END;
    BEGIN
        EXECUTE IMMEDIATE 'SELECT raster FROM GTS_PRUEF_R WHERE id = :1' INTO gr USING id_d;
        report('D', gr);
        say('    Wert 5/7 Band 0    ' || list('SDO_GEOR.getCellValue(:g, 0, 5, 7, ''0'')', gr) || '   (Soll 157)');
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER Bericht D: ' || SQLERRM);
    END;
    BEGIN
        EXECUTE IMMEDIATE 'SELECT XMLSERIALIZE(DOCUMENT t.raster.metadata AS CLOB) FROM GTS_PRUEF_R t WHERE t.id = :1' INTO hex USING id_c;
        say('  XMLSERIALIZE in SQL: ok, ' || LENGTH(hex) || ' Zeichen');
    EXCEPTION
        WHEN OTHERS THEN
            say('  FEHLER XMLSERIALIZE in SQL: ' || SQLERRM);
    END;

    say('===== 7 Aufraeumen');
    ddl('DROP TABLE GTS_PRUEF_R PURGE');
    ddl('DROP TABLE GTS_PRUEF_R_RDT PURGE');
    ddl('DROP SEQUENCE GTS_PRUEF_R_SEQ');
    SELECT COUNT(*) INTO v FROM user_sdo_geor_sysdata WHERE table_name = 'GTS_PRUEF_R';
    say('  noch registriert: ' || v);
    SELECT COUNT(*) INTO v FROM user_objects WHERE object_name LIKE 'GTS_PRUEF%';
    say('  noch vorhandene Objekte GTS_PRUEF_*: ' || v);
END;
/
