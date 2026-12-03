package org.iaagente.iaagente.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@ConfigurationProperties(prefix = "agent")
public class AgentProperties {

    private Llm llm = new Llm();
    private Prompt prompt = new Prompt();
    private Sandbox sandbox = new Sandbox();
    private Budget budget = new Budget();

    public Llm getLlm() {
        return llm;
    }

    public void setLlm(Llm llm) {
        this.llm = llm;
    }

    public Prompt getPrompt() {
        return prompt;
    }

    public void setPrompt(Prompt prompt) {
        this.prompt = prompt;
    }

    public Sandbox getSandbox() {
        return sandbox;
    }

    public void setSandbox(Sandbox sandbox) {
        this.sandbox = sandbox;
    }

    public Budget getBudget() {
        return budget;
    }

    public void setBudget(Budget budget) {
        this.budget = budget;
    }

    public static class Llm {
        private String baseUrl = "https://api.deepseek.com";
        private String apiKey = "";
        private String modelName = "deepseek-flash";
        private double temperature = 0.0;
        private int timeoutSeconds = 180;
        private int maxRetries = 0;
        private boolean logRequests = false;
        private boolean logResponses = false;
        private boolean dynamicMemoryWindow = true;
        private int minMemoryMessages = 40;
        private int maxMemoryMessages = 90;
        private int memoryHeadroomMessages = 35;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModelName() {
            return modelName;
        }

        public void setModelName(String modelName) {
            this.modelName = modelName;
        }

        public double getTemperature() {
            return temperature;
        }

        public void setTemperature(double temperature) {
            this.temperature = temperature;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public boolean isLogRequests() {
            return logRequests;
        }

        public void setLogRequests(boolean logRequests) {
            this.logRequests = logRequests;
        }

        public boolean isLogResponses() {
            return logResponses;
        }

        public void setLogResponses(boolean logResponses) {
            this.logResponses = logResponses;
        }

        public boolean isDynamicMemoryWindow() {
            return dynamicMemoryWindow;
        }

        public void setDynamicMemoryWindow(boolean dynamicMemoryWindow) {
            this.dynamicMemoryWindow = dynamicMemoryWindow;
        }

        public int getMinMemoryMessages() {
            return minMemoryMessages;
        }

        public void setMinMemoryMessages(int minMemoryMessages) {
            this.minMemoryMessages = minMemoryMessages;
        }

        public int getMaxMemoryMessages() {
            return maxMemoryMessages;
        }

        public void setMaxMemoryMessages(int maxMemoryMessages) {
            this.maxMemoryMessages = maxMemoryMessages;
        }

        public int getMemoryHeadroomMessages() {
            return memoryHeadroomMessages;
        }

        public void setMemoryHeadroomMessages(int memoryHeadroomMessages) {
            this.memoryHeadroomMessages = memoryHeadroomMessages;
        }
    }

    public static class Prompt {
        private String profile = "java-spring";
        private String coreResource = "classpath:prompts/core-agent.md";
        private String profilesBasePath = "classpath:prompts/profiles/";

        public String getProfile() {
            return profile;
        }

        public void setProfile(String profile) {
            this.profile = profile;
        }

        public String getCoreResource() {
            return coreResource;
        }

        public void setCoreResource(String coreResource) {
            this.coreResource = coreResource;
        }

        public String getProfilesBasePath() {
            return profilesBasePath;
        }

        public void setProfilesBasePath(String profilesBasePath) {
            this.profilesBasePath = profilesBasePath;
        }
    }

    public static class Sandbox {
        private List<String> allowedPaths = new ArrayList<>(List.of("workspace"));
        private Set<String> blockedNames = new LinkedHashSet<>(Set.of(
                ".env", ".git", ".ssh", ".aws", "id_rsa", "id_ed25519", "credentials.json"
        ));
        private Set<String> ignoredDirs = new LinkedHashSet<>(Set.of(
                "node_modules", "target", ".git", ".next", "build", "dist", ".idea", "coverage"
        ));
        private int commandTimeoutSeconds = 180;
        private String memoryDir = "agent_workspace_states";

        public List<String> getAllowedPaths() {
            return allowedPaths;
        }

        public void setAllowedPaths(List<String> allowedPaths) {
            this.allowedPaths = allowedPaths;
        }

        public Set<String> getBlockedNames() {
            return blockedNames;
        }

        public void setBlockedNames(Set<String> blockedNames) {
            this.blockedNames = blockedNames;
        }

        public Set<String> getIgnoredDirs() {
            return ignoredDirs;
        }

        public void setIgnoredDirs(Set<String> ignoredDirs) {
            this.ignoredDirs = ignoredDirs;
        }

        public int getCommandTimeoutSeconds() {
            return commandTimeoutSeconds;
        }

        public void setCommandTimeoutSeconds(int commandTimeoutSeconds) {
            this.commandTimeoutSeconds = commandTimeoutSeconds;
        }

        public String getMemoryDir() {
            return memoryDir;
        }

        public void setMemoryDir(String memoryDir) {
            this.memoryDir = memoryDir;
        }
    }

    public static class Budget {
        private int maxToolCallsPerTask = 25;
        private int maxReadCallsPerTask = 40;
        private int maxToolOutputChars = 8000;
        private int maxSourceFileChars = 50000;
        private double inputCostPerMillionUsd = 0.15;
        private double outputCostPerMillionUsd = 0.60;

        public int getMaxToolCallsPerTask() {
            return maxToolCallsPerTask;
        }

        public void setMaxToolCallsPerTask(int maxToolCallsPerTask) {
            this.maxToolCallsPerTask = maxToolCallsPerTask;
        }

        public int getMaxReadCallsPerTask() {
            return maxReadCallsPerTask;
        }

        public void setMaxReadCallsPerTask(int maxReadCallsPerTask) {
            this.maxReadCallsPerTask = maxReadCallsPerTask;
        }

        public int getMaxToolOutputChars() {
            return maxToolOutputChars;
        }

        public void setMaxToolOutputChars(int maxToolOutputChars) {
            this.maxToolOutputChars = maxToolOutputChars;
        }

        public int getMaxSourceFileChars() {
            return maxSourceFileChars;
        }

        public void setMaxSourceFileChars(int maxSourceFileChars) {
            this.maxSourceFileChars = maxSourceFileChars;
        }

        public double getInputCostPerMillionUsd() {
            return inputCostPerMillionUsd;
        }

        public void setInputCostPerMillionUsd(double inputCostPerMillionUsd) {
            this.inputCostPerMillionUsd = inputCostPerMillionUsd;
        }

        public double getOutputCostPerMillionUsd() {
            return outputCostPerMillionUsd;
        }

        public void setOutputCostPerMillionUsd(double outputCostPerMillionUsd) {
            this.outputCostPerMillionUsd = outputCostPerMillionUsd;
        }
    }
}
