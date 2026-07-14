CREATE OR REPLACE PROCEDURE STS (
  p_rid  IN  INTEGER,
  p_tiff OUT BLOB
)
AS
  gr SDO_GEORASTER;
BEGIN
  SELECT raster
  INTO   gr
  FROM   gr_simple
  WHERE  rid = p_rid
  FOR UPDATE;

  DBMS_LOB.CREATETEMPORARY(p_tiff, TRUE);
  SDO_GEOR.exportTo(gr, NULL, 'TIFF', p_tiff);

  COMMIT;
END;
/

EXEC STS(3); -- Zahl nur Beispiel

SELECT rid FROM gr_simple ORDER BY rid; -- Für FCombobBox

SELECT argument_name, in_out, position, data_type
FROM   user_arguments
WHERE  object_name = 'STS'
ORDER  BY position;

SHOW ERRORS PROCEDURE STS;
