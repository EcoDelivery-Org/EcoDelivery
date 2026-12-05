#!/usr/bin/env python3
"""Populates a running EcoDelivery with demo data, through the REST API.

Going through the API means the business rules apply, and it works with any database.
Running it again only adds what is missing. Needs only the Python standard library.

    python seed.py                          # tries localhost:8080, then localhost:3000 (Docker)
    python seed.py --url http://host:port

With security enabled, set ECODELIVERY_ADMIN_EMAIL and ECODELIVERY_ADMIN_PASSWORD.
"""

import argparse
import json
import os
import sys
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

DEFAULT_URLS = ("http://localhost:8080", "http://localhost:3000")

COMPANIES = ["EcoCargo Lda", "Ria Express", "Salinas Entregas"]

# name, email, phone, company (None = not eligible to use the fleet, BR7)
COURIERS = [
    ("Ana Silva", "ana.silva@ecocargo.pt", "910000001", "EcoCargo Lda"),
    ("Rui Costa", "rui.costa@ecocargo.pt", "910000002", "EcoCargo Lda"),
    ("Marta Lopes", "marta.lopes@riaexpress.pt", "910000004", "Ria Express"),
    ("Tiago Ferreira", "tiago.ferreira@riaexpress.pt", "910000005", "Ria Express"),
    ("Inês Rocha", "ines.rocha@salinas.pt", "910000006", "Salinas Entregas"),
    ("Pedro Nunes", "pedro.nunes@salinas.pt", "910000007", "Salinas Entregas"),
    ("Freelancer Sem Empresa", "free@example.com", "910000003", None),
]

# name, address, capacity, latitude, longitude
HUBS = [
    ("Hub Aveiro Centro", "Praça do Peixe, Aveiro", 10, 40.6405, -8.6538),
    ("Hub Universidade", "Campus de Santiago, Aveiro", 8, 40.6302, -8.6579),
    ("Hub Estação", "Largo da Estação, Aveiro", 12, 40.6443, -8.6409),
    ("Hub Glicínias", "Rua D. Manuel Barbuda, Aveiro", 6, 40.6264, -8.6444),
]

# serial, model, cargo capacity (kg), battery (%), hub
BIKES = [
    ("EB-0001", "Cargo Pro 200", 120, 95, "Hub Aveiro Centro"),
    ("EB-0002", "Cargo Pro 200", 120, 60, "Hub Aveiro Centro"),
    ("EB-0003", "Cargo Lite 100", 80, 15, "Hub Universidade"),
    ("EB-0004", "Cargo Lite 100", 80, 100, "Hub Universidade"),
    ("EB-0101", "Cargo Pro 200", 120, 88, "Hub Aveiro Centro"),
    ("EB-0102", "Cargo Lite 100", 80, 72, "Hub Aveiro Centro"),
    ("EB-0103", "Cargo Max 300", 180, 91, "Hub Universidade"),
    ("EB-0104", "Cargo Pro 200", 120, 47, "Hub Universidade"),
    ("EB-0105", "Cargo Max 300", 180, 100, "Hub Estação"),
    ("EB-0106", "Cargo Lite 100", 80, 83, "Hub Estação"),
    ("EB-0107", "Cargo Pro 200", 120, 12, "Hub Estação"),
    ("EB-0108", "Cargo Max 300", 180, 66, "Hub Glicínias"),
    ("EB-0109", "Cargo Lite 100", 80, 54, "Hub Glicínias"),
    ("EB-0110", "Cargo Pro 200", 120, 78, "Hub Glicínias"),
]


class Api:
    def __init__(self, url):
        self.url = url.rstrip("/")
        self.token = None

    def call(self, method, path, body=None):
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        data = None if body is None else json.dumps(body).encode("utf-8")
        request = Request(self.url + path, data=data, headers=headers, method=method)
        with urlopen(request, timeout=15) as response:
            content = response.read()
        return json.loads(content) if content else None

    def attempt(self, label, method, path, body=None):
        """A demo activity: a refusal by a business rule is reported, not fatal."""
        try:
            result = self.call(method, path, body)
            print("  + " + label)
            return result
        except HTTPError as error:
            print("  - %s: ignorado (%s)" % (label, detail(error)))
            return None


def detail(error):
    try:
        return json.loads(error.read())["detail"]
    except (ValueError, KeyError):
        return "HTTP %s" % error.code


def connect(url):
    for candidate in ([url] if url else DEFAULT_URLS):
        api = Api(candidate)
        try:
            email = os.environ.get("ECODELIVERY_ADMIN_EMAIL")
            password = os.environ.get("ECODELIVERY_ADMIN_PASSWORD")
            if email and password:
                try:
                    api.token = api.call("POST", "/api/auth/login",
                                         {"email": email, "password": password})["accessToken"]
                except HTTPError:
                    pass  # security disabled, or wrong credentials: the next call tells
            api.call("GET", "/api/hubs")
            return api
        except HTTPError as error:
            if error.code in (401, 403):
                sys.exit("%s tem a segurança ligada: defina ECODELIVERY_ADMIN_EMAIL e "
                         "ECODELIVERY_ADMIN_PASSWORD com a conta de administrador." % candidate)
        except (URLError, OSError, ValueError):
            pass
    sys.exit("Não encontrei o EcoDelivery em %s. Arranque a aplicação primeiro."
             % (url or " nem em ".join(DEFAULT_URLS)))


def ensure(api, path, key, items):
    """Creates the missing items. Returns the ids by key, and the keys created now."""
    ids = {item[key]: item["id"] for item in api.call("GET", path)}
    created = set()
    for body in items:
        if body[key] not in ids:
            ids[body[key]] = api.call("POST", path, body)["id"]
            created.add(body[key])
    print("%-16s %d criados, %d já existiam" % (path.split("/")[-1], len(created), len(items) - len(created)))
    return ids, created


def activity(api, couriers, hubs, bikes, companies):
    print("Atividade de demonstração:")
    api.attempt("política da empresa Ria Express", "PUT",
                "/api/companies/%d/policy" % companies["Ria Express"],
                {"maxUsageDurationMinutes": 180, "depositAmount": 5})

    def start(email, serial):
        return api.attempt("%s começa a usar %s" % (email, serial), "POST", "/api/reservations/immediate",
                           {"courierId": couriers[email], "bikeId": bikes[serial]})

    # finished trips, for the history and the payments
    for email, serial, destination, battery in [
            ("ana.silva@ecocargo.pt", "EB-0101", "Hub Estação", 70),
            ("rui.costa@ecocargo.pt", "EB-0103", "Hub Aveiro Centro", 64),
            ("marta.lopes@riaexpress.pt", "EB-0105", "Hub Universidade", 81),
            ("ana.silva@ecocargo.pt", "EB-0106", "Hub Glicínias", 55)]:
        if start(email, serial):
            api.attempt("%s devolvida em %s" % (serial, destination), "POST",
                        "/api/hubs/%d/docked" % hubs[destination],
                        {"bikeId": bikes[serial], "batteryLevel": battery})

    # one session still running and one reservation waiting to be started
    start("tiago.ferreira@riaexpress.pt", "EB-0108")
    api.attempt("reserva de EB-0102 por ines.rocha@salinas.pt", "POST", "/api/reservations",
                {"courierId": couriers["ines.rocha@salinas.pt"], "bikeId": bikes["EB-0102"]})

    for serial, description, priority, category, technician in [
            ("EB-0107", "Bateria não carrega", "HIGH", "BATTERY", "Carlos Mendes"),
            ("EB-0109", "Travão traseiro com folga", "MEDIUM", "BRAKES", None)]:
        api.attempt("ticket de manutenção para %s" % serial, "POST", "/api/maintenance/tickets",
                    {"bikeId": bikes[serial], "description": description, "priority": priority,
                     "defectCategory": category, "technician": technician})


def main():
    parser = argparse.ArgumentParser(description="Povoa o EcoDelivery com dados de demonstração.")
    parser.add_argument("--url", help="endereço da aplicação")
    api = connect(parser.parse_args().url)
    print("A povoar " + api.url)

    companies, _ = ensure(api, "/api/companies", "name", [{"name": name} for name in COMPANIES])
    couriers, _ = ensure(api, "/api/couriers", "email", [
        {"name": name, "email": email, "phone": phone, "companyId": companies.get(company)}
        for name, email, phone, company in COURIERS])
    hubs, _ = ensure(api, "/api/hubs", "name", [
        {"name": name, "address": address, "capacity": capacity, "latitude": latitude,
         "longitude": longitude, "boundaryRadiusMeters": 50}
        for name, address, capacity, latitude, longitude in HUBS])
    bikes, new_bikes = ensure(api, "/api/bikes", "serialNumber", [
        {"serialNumber": serial, "model": model, "cargoCapacityKg": cargo, "batteryLevel": battery,
         "hubId": hubs[hub], "status": "AVAILABLE"}
        for serial, model, cargo, battery, hub in BIKES])

    # only the first time, so that running again does not pile up trips and tickets
    if "EB-0101" in new_bikes:
        activity(api, couriers, hubs, bikes, companies)
    print("Concluído.")


if __name__ == "__main__":
    try:
        main()
    except HTTPError as error:
        sys.exit("Erro em %s: %s" % (error.url, detail(error)))
