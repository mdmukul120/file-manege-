<?php
declare(strict_types=1);

if (is_file(__DIR__ . '/../vendor/autoload.php')) {
    require __DIR__ . '/../vendor/autoload.php';
}

header('Content-Type: application/json');

$path = parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH);

if ($path === '/') {
    echo json_encode([
        'service' => 'rtsplays-server',
        'runtime' => 'php/frankenphp on vercel',
        'message' => 'Put your endpoint files (health.php, data/*.php, ...) into server/public/.',
    ], JSON_UNESCAPED_SLASHES);
    exit;
}

if ($path === '/health') {
    echo json_encode(['status' => 'ok']);
    exit;
}

http_response_code(404);
echo json_encode(['error' => 'not found']);
