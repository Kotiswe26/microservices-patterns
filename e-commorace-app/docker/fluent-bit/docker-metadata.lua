-- Attach Docker container name from config.v2.json (works on Docker Desktop / Compose).
function enrich(tag, timestamp, record)
    local path = record["filepath"]
    if path == nil then
        return 1, timestamp, record
    end

    local container_id = string.match(path, "/var/lib/docker/containers/([^/]+)/")
    if container_id == nil then
        return 1, timestamp, record
    end

    record["container_id"] = container_id

    local config_path = "/var/lib/docker/containers/" .. container_id .. "/config.v2.json"
    local f = io.open(config_path, "r")
    if f == nil then
        return 1, timestamp, record
    end

    local content = f:read("*a")
    f:close()

    local name = string.match(content, '"Name"%s*:%s*"/([^"]+)"')
    if name == nil then
        name = string.match(content, '"Name"%s*:%s*"([^"]+)"')
    end
    if name ~= nil then
        record["container_name"] = name
    end

    return 2, timestamp, record
end
