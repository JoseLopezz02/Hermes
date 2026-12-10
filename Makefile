DOCKER_COMPOSE = docker compose -f docker-compose-dev.yaml

.DEFAULT_GOAL := help

# Colors
CYAN=\033[36m
GREEN=\033[32m
YELLOW=\033[33m
RESET=\033[0m


help: ## ℹ️  Show available commands
	@echo ""
	@echo "$(CYAN)Available commands:$(RESET)"
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | sort | \
		awk 'BEGIN {FS = ":.*?## "}; {printf "  $(GREEN)%-15s$(RESET) %s\n", $$1, $$2}'
	@echo ""

start: ## 🚀 Start all services
	@echo "$(YELLOW)🚀 Starting all services...$(RESET)"
	$(DOCKER_COMPOSE) build
	$(DOCKER_COMPOSE) up -d
	@echo "$(GREEN)✅ All services are up and running.$(RESET)"

down: ## 🛑 Stop all services
	@echo "$(YELLOW)🛑 Stopping all services...$(RESET)"
	$(DOCKER_COMPOSE) down
	@echo "$(GREEN)✅ All services stopped.$(RESET)"

restart: ## 🔄 Restart all services
	@$(MAKE) down
	@$(MAKE) up

build: ## 🔨 Build all images (use make build NC=true to skip cache)
	@echo "$(YELLOW)🔨 Building images...$(RESET)"
ifeq ($(NC),true)
	$(DOCKER_COMPOSE) build --no-cache
else
	$(DOCKER_COMPOSE) build
endif
	@echo "$(GREEN)✅ Build completed.$(RESET)"

logs: ## 📜 Show logs for a service (e.g., make logs SERVICE=backend)
	@if [ -z "$(SERVICE)" ]; then \
		echo "$(CYAN)Usage: make logs SERVICE=service_name$(RESET)"; \
	else \
		echo "$(YELLOW)📜 Showing logs for $(SERVICE)...$(RESET)"; \
		$(DOCKER_COMPOSE) logs -f $(SERVICE); \
	fi