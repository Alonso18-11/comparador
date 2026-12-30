-- Cuotas vigentes, con el DNI como texto para conservar los ceros iniciales.
SELECT DOCUMENTO, IMPORTE
FROM CUOTAS
WHERE ESTADO = 'VIGENTE'
ORDER BY DOCUMENTO;
