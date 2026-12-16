#!/usr/bin/env python3
import csv
import os
import shutil
from datetime import datetime
from collections import Counter

DESTINO = os.path.expanduser("~/myapp/catalogo_maestro.csv")

# Categoría, nombre original, nombre visible, observaciones
datos = []

def agregar(categoria, original, visible=None, nota=""):
    datos.append({
        "categoria": categoria,
        "nombre_original": original,
        "nombre_visible": visible or original,
        "observaciones": nota,
        "estado_prueba": "funciona_según_lista_del_usuario"
    })

# ANDEN TV PACK FUTBOL
agregar("ANDEN TV PACK FUTBOL", "tnt sport premium")
agregar("ANDEN TV PACK FUTBOL", "espn premium")

# ARGENTINA
agregar("ARGENTINA", "ar | Fox sports 1 hd")
agregar("ARGENTINA", "ar | fox sport 2 hd", "ESPN 2",
        "Nombre visible corregido según anotación del usuario")
agregar("ARGENTINA", "ar | fox sports 3 hd", "ESPN 7",
        "Nombre visible corregido según anotación del usuario")
agregar("ARGENTINA", "ar | telefe hd")
agregar("ARGENTINA", "ar | tyc sports hd")
agregar("ARGENTINA", "ar | espn 2 hd")
agregar("ARGENTINA", "ar | deportv", "ESPN 1",
        "Nombre visible corregido según anotación del usuario")
agregar("ARGENTINA", "ar | canal 13 hd (sat)")
agregar("ARGENTINA", "ar | el nueve hd (sat)")
agregar("ARGENTINA", "ar | c5n hd")
agregar("ARGENTINA", "ar | volver", "América TV",
        "Nombre visible corregido según anotación del usuario")
agregar("ARGENTINA", "ar | telemax hd")
agregar("ARGENTINA", "ar | a24 hd")
agregar("ARGENTINA", "ar-| argentinisima hd")
agregar("ARGENTINA", "ar-| el garage tv hd")
agregar("ARGENTINA", "ar | noticias tn hd")
agregar("ARGENTINA", "ar | ciudad magazine")
agregar("ARGENTINA", "EsPñ pREMIUM", "ESPN Premium",
        "Opción 2 de ESPN Premium en ANDEN TV PACK FUTBOL")
agregar("ARGENTINA", "ar | telefe hd (sat)")
agregar("ARGENTINA", "ar | tyc sport fhd (sat)")

# CINE PREMIUM
for nombre in [
    "a3series hd",
    "a&e hd",
    "amc hd",
    "amc series hd",
    "axn hd",
    "cinecanal hd",
    "cine latino",
    "cinemax hd",
    "de pelicula hd",
    "golden hd",
    "golden edge hd",
    "hbo hd",
    "hbo 2 hd",
    "hbo family hd",
    "hbo plus hd (sat)",
    "hbo pop hd",
    "hbo signature hd (sat)",
    "hbo xtreme hd",
    "sony hd",
    "sony movies hd",
    "space chanel hd",
    "star channel hd",
    "studio universal hd",
    "tnt hd",
    "tnt series hd",
    "universal channel hd",
    "universal crime hd",
    "warner hd",
    "dhe",
]:
    agregar("CINE PREMIUM", nombre)

# DOCUMENTALES
agregar("DOCUMENTALES", "animal planet hd")
agregar("DOCUMENTALES", "canal cocina hd")
agregar("DOCUMENTALES", "discovery channel hd")
agregar("DOCUMENTALES", "discovery familia hd")
agregar("DOCUMENTALES", "discovery science")
agregar("DOCUMENTALES", "discovery theather hd (sat)")
agregar("DOCUMENTALES", "discovery turbo hd")
agregar("DOCUMENTALES", "History hd")
agregar("DOCUMENTALES", "history 2 hd")
agregar("DOCUMENTALES", "home & health 4k")
agregar("DOCUMENTALES", "hola! tv")
agregar("DOCUMENTALES", "lifetime hd")
agregar("DOCUMENTALES", "love nature fhd")
agregar("DOCUMENTALES", "national geographic hd")
agregar("DOCUMENTALES", "national geographic wild",
        "Nat Geo Mundo",
        "Nombre visible corregido según anotación del usuario")
agregar("DOCUMENTALES", "tlc hd")

# DEPORTES GENERAL
agregar("DEPORTES GENERAL", "lat | espn 3 hd")
agregar("DEPORTES GENERAL", "lat | espn 1 hd")
agregar("DEPORTES GENERAL", "lat | espn 5 hd")
agregar("DEPORTES GENERAL", "lat | directv sports hd +")
agregar("DEPORTES GENERAL", "lat | espn 4 hd")
agregar("DEPORTES GENERAL", "lat | espn 2 hd")
agregar("DEPORTES GENERAL", "lat | directv sports 2 hd")
agregar("DEPORTES GENERAL", "lat | ntn sports hd ar",
        "TNT Sports Premium",
        "Segunda opción de TNT Sports Premium en ANDEN TV PACK FUTBOL")

# DEPORTES PERU
for nombre in [
    "espn 1 hd",
    "espn 6 hd",
    "espn 3 hd",
    "espn 7 hd",
    "d sports peru hd",
    "d sports 2 hd",
    "d sports+ sd",
    "tyc sports fhd",
]:
    agregar("DEPORTES PERU", nombre)

# INFANTIL
for nombre in [
    "cartoon network hd",
    "cartoonito hd",
    "discovery kids hd",
    "disney jr hd",
    "dreamworks hd",
    "nick hd",
    "nick jr hd",
    "nickelodeon hd",
]:
    agregar("INFANTIL", nombre)

# Comprobaciones antes de escribir
esperado_por_categoria = {
    "ANDEN TV PACK FUTBOL": 2,
    "ARGENTINA": 20,
    "CINE PREMIUM": 29,
    "DOCUMENTALES": 16,
    "DEPORTES GENERAL": 8,
    "DEPORTES PERU": 8,
    "INFANTIL": 8,
}

conteo = Counter(d["categoria"] for d in datos)

if len(datos) != 91 or dict(conteo) != esperado_por_categoria:
    print("ERROR: el catálogo no coincide con las cantidades previstas.")
    print("Total:", len(datos))
    print("Por categoría:", dict(conteo))
    raise SystemExit(1)

# Copia de seguridad si ya existe un catálogo
if os.path.exists(DESTINO):
    marca = datetime.now().strftime("%Y%m%d_%H%M%S")
    respaldo = DESTINO + ".bak_" + marca
    shutil.copy2(DESTINO, respaldo)
    print("Copia de seguridad:", respaldo)

campos = [
    "categoria",
    "nombre_original",
    "nombre_visible",
    "observaciones",
    "estado_prueba",
]

with open(DESTINO, "w", encoding="utf-8-sig", newline="") as archivo:
    escritor = csv.DictWriter(archivo, fieldnames=campos)
    escritor.writeheader()
    escritor.writerows(datos)

print("\nCATÁLOGO MAESTRO CREADO")
print("Archivo:", DESTINO)
print("Total de entradas:", len(datos))
print("\nEntradas por categoría:")
for categoria, cantidad in esperado_por_categoria.items():
    print(f"  {categoria}: {cantidad}")

print("\nNo se modificó el código Android ni se eliminaron otros archivos.")
