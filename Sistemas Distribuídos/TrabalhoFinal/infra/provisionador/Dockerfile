FROM python:3.12-slim
# A imagem também contém jsonschema, usada por scripts/validar-contratos.sh.
WORKDIR /app
RUN pip install --no-cache-dir boto3==1.44.10 jsonschema==4.26.0 referencing==0.37.0
COPY provisionar.py .
CMD ["python", "-u", "provisionar.py"]
