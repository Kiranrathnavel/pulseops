SHELL := /bin/bash
NAMESPACE ?= pulseops
RELEASE ?= pulseops
IMAGE_TAG ?= 0.1.0-SNAPSHOT
IMAGE_REGISTRY ?= ghcr.io/kiranrathnavel
K6_API_KEY ?=

SERVICES := eureka-server api-gateway alert-ingestion-service rule-engine-service incident-lifecycle-service escalation-service notification-dispatch-service audit-service
K8S_SERVICES := api-gateway alert-ingestion-service rule-engine-service incident-lifecycle-service escalation-service notification-dispatch-service audit-service ops-console

.PHONY: help build-images kind-load k8s-validate k8s-up k8s-down k8s-status keda-up helm-up helm-down verify load-test

help:
	@echo "PulseOps Kubernetes & Build Targets:"
	@echo "  make k8s-validate   Render Kustomize manifests offline"
	@echo "  make build-images   Build all 8 Java service images + ops-console image"
	@echo "  make kind-load      Load local PulseOps container images into kind"
	@echo "  make k8s-up         Deploy Kustomize base + infra + services"
	@echo "  make keda-up        Install KEDA ScaledObjects + ingestion HPA"
	@echo "  make k8s-status     Show pods, services, HPA, and ScaledObjects"
	@echo "  make k8s-down       Delete KEDA and core PulseOps Kustomize resources"
	@echo "  make helm-up        Deploy via Helm chart using dev overlay"
	@echo "  make helm-down      Uninstall Helm release"
	@echo "  make verify         Run Maven tests and Next.js checks locally"
	@echo "  make load-test      Run k6 5,000 alerts/min load test (requires K6_API_KEY)"

k8s-validate:
	kubectl kustomize k8s/ >/dev/null
	kubectl kustomize k8s/keda/ >/dev/null
	@echo "Kustomize validation passed for k8s/ and k8s/keda/."

build-images:
	@for svc in $(SERVICES); do \
		echo "Building $(IMAGE_REGISTRY)/pulseops-$$svc:$(IMAGE_TAG)"; \
		docker build -f services/$$svc/Dockerfile -t $(IMAGE_REGISTRY)/pulseops-$$svc:$(IMAGE_TAG) .; \
	done
	docker build -f ops-console/Dockerfile -t $(IMAGE_REGISTRY)/pulseops-ops-console:$(IMAGE_TAG) ops-console

kind-load:
	@for svc in $(K8S_SERVICES); do \
		kind load docker-image $(IMAGE_REGISTRY)/pulseops-$$svc:$(IMAGE_TAG); \
	done

k8s-up:
	kubectl create namespace $(NAMESPACE) --dry-run=client -o yaml | kubectl apply -f -
	@if ! kubectl -n $(NAMESPACE) get secret pulseops-secrets >/dev/null 2>&1; then \
		echo "ERROR: Secret 'pulseops-secrets' not found in namespace $(NAMESPACE)."; \
		echo "Create it first from k8s/base/02-secrets.yaml.example before running k8s-up."; \
		exit 1; \
	fi
	kubectl apply -k k8s/
	kubectl -n $(NAMESPACE) wait --for=condition=complete job/kafka-topic-init --timeout=180s

keda-up:
	kubectl apply -k k8s/keda/

k8s-status:
	kubectl -n $(NAMESPACE) get pods,svc,hpa
	-kubectl -n $(NAMESPACE) get scaledobjects

k8s-down:
	-kubectl delete -k k8s/keda/ --ignore-not-found=true
	kubectl delete -k k8s/ --ignore-not-found=true

helm-up:
	helm upgrade --install $(RELEASE) ./helm/pulseops -n $(NAMESPACE) --create-namespace -f ./helm/pulseops/values-dev.yaml

helm-down:
	helm uninstall $(RELEASE) -n $(NAMESPACE)

verify:
	./mvnw -B -Dtest='!*IntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false test
	cd ops-console && npm run lint && npm run typecheck && npm test

load-test:
	@test -n "$(K6_API_KEY)" || (echo "Set K6_API_KEY=<valid-pulseops-api-key>" && exit 1)
	K6_API_KEY=$(K6_API_KEY) k6 run load-tests/k6/alert-ingestion-load.js
