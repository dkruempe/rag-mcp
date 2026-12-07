require "fileutils"
require "securerandom"

class RagMcp < Formula
  desc "Local knowledge base with MCP search, citations and offline embeddings"
  homepage "https://github.com/dkruempe/rag-mcp"
  url "https://github.com/dkruempe/rag-mcp/releases/download/v0.2.0/kb-0.2.0.tar.gz"
  sha256 "ec50b6cfdd866ba240958f37529170eb9702e843f24dc715282d31849ec23f79"
  license "Apache-2.0"
  version "0.2.0"

  depends_on "openjdk@21"

  def install
    libexec.install "kb.jar"
    (libexec/"bin").install "bin/rag-mcp"
    (bin/"rag-mcp").write_env_script libexec/"bin/rag-mcp",
      RAG_MCP_CONFIG_DIR: etc/"rag-mcp",
      JAVA_HOME: Formula["openjdk@21"].opt_prefix
  end

  def post_install
    (etc/"rag-mcp").mkpath
    (var/"rag-mcp").mkpath
    (var/"log/rag-mcp").mkpath
    install_env = etc/"rag-mcp/install.env"
    install_env.delete if install_env.exist?
    install_env.write <<~EOS
      RAG_MCP_VERSION='#{version}'
      RAG_MCP_APP_ROOT='#{opt_prefix}'
      RAG_MCP_DATA_DIR='#{var}/rag-mcp'
      RAG_MCP_LOG_DIR='#{var}/log/rag-mcp'
      RAG_MCP_CONFIG_DIR='#{etc}/rag-mcp'
      RAG_MCP_HOST='127.0.0.1'
      RAG_MCP_PORT='8080'
      RAG_MCP_SYSTEM='false'
      RAG_MCP_REPO='dkruempe/rag-mcp'
    EOS
    install_env.chmod(0600)
    token = etc/"rag-mcp/mcp-token"
    token.write(SecureRandom.hex(32)) unless token.exist?
    token.chmod(0600)
    system bin/"rag-mcp", "init" unless (var/"rag-mcp/derby").exist?
    # init writes application.yml into KB_HOME; the launcher reads it from the
    # configuration directory, so move it once.
    config = var/"rag-mcp/application.yml"
    target = etc/"rag-mcp/application.yml"
    if config.exist? && !target.exist?
      FileUtils.cp(config, target)
      FileUtils.rm_f(config)
    end
    target.chmod(0600) if target.exist?
  end

  service do
    run [opt_bin/"rag-mcp", "__serve"]
    environment_variables "RAG_MCP_CONFIG_DIR" => etc/"rag-mcp",
                          "KB_LOG_FILE" => var/"log/rag-mcp/kb.log"
    keep_alive true
    working_dir var/"rag-mcp"
    log_path var/"log/rag-mcp/console.log"
    error_log_path var/"log/rag-mcp/console.log"
  end

  test do
    assert_match "rag-mcp", shell_output("#{bin}/rag-mcp version")
  end

  def caveats
    <<~EOS
      Data:    #{var}/rag-mcp
      Config:  #{etc}/rag-mcp/application.yml
      Logs:    #{var}/log/rag-mcp/kb.log
      Token:   rag-mcp config token
      Start:   brew services start rag-mcp
      Clients: rag-mcp connect
    EOS
  end
end
