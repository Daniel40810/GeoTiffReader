CREATE OR REPLACE PROCEDURE STS_IMPORT (
  p_tiff IN  BLOB,
  p_rid  OUT INTEGER
)
AS
  gr SDO_GEORASTER;
BEGIN
  SELECT NVL(MAX(rid), 0) + 1 INTO p_rid FROM gr_simple;

  INSERT INTO gr_simple (rid, raster)
  VALUES (p_rid, SDO_GEOR.init('GR_SIMPLE_RDT', p_rid));

  SELECT raster INTO gr FROM gr_simple WHERE rid = p_rid FOR UPDATE;

  SDO_GEOR.importFrom(gr, NULL, 'TIFF', p_tiff);

  UPDATE gr_simple SET raster = gr WHERE rid = p_rid;

  COMMIT;
END;
/

SHOW ERRORS PROCEDURE STS_IMPORT;