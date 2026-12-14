<?php

use App\Http\Controllers\V1\AccessController;
use App\Http\Controllers\V1\AccountController;
use App\Http\Controllers\V1\AdminController;
use App\Http\Controllers\V1\AuthController;
use App\Http\Controllers\V1\SyncController;
use Illuminate\Support\Facades\Route;

Route::prefix('v1')->group(function () {
    Route::prefix('auth')->middleware('throttle:auth')->group(function () {
        Route::post('register', [AuthController::class, 'register']);
        Route::post('verify', [AuthController::class, 'verify']);
        Route::post('resend', [AuthController::class, 'resend']);
        Route::post('login', [AuthController::class, 'login']);
        Route::post('password/forgot', [AuthController::class, 'forgot']);
        Route::post('password/reset', [AuthController::class, 'reset']);
        Route::post('provider', [AuthController::class, 'provider']);
        Route::post('refresh', [AuthController::class, 'refresh']);
    });
    Route::get('deletions/{id}', [AccountController::class, 'deletionStatus'])->middleware('throttle:auth');
    Route::get('access/public-key', [AccessController::class, 'publicKey']);

    Route::middleware('auth:sanctum')->group(function () {
        Route::post('auth/logout', [AuthController::class, 'logout']);
        Route::post('auth/logout-all', [AuthController::class, 'logoutAll']);
        Route::post('auth/mfa/setup', [AuthController::class, 'mfaSetup']);
        Route::post('auth/mfa/verify', [AuthController::class, 'mfaVerify'])->middleware('throttle:auth');

        Route::get('me', [AccountController::class, 'me']);
        Route::delete('me', [AccountController::class, 'destroy']);
        Route::get('devices', [AccountController::class, 'devices']);
        Route::delete('devices/{id}', [AccountController::class, 'revokeDevice']);

        Route::post('sync/push', [SyncController::class, 'push']);
        Route::get('sync/pull', [SyncController::class, 'pull']);

        Route::get('access', [AccessController::class, 'show']);
        Route::post('purchases/verify', [AccessController::class, 'verify']);
        Route::post('purchases/restore', [AccessController::class, 'verify']);

        Route::prefix('admin')->middleware('throttle:admin')->group(function () {
            Route::middleware('role:owner|manager')->group(function () {
                Route::get('overview', [AdminController::class, 'overview']);
                Route::post('lookup', [AdminController::class, 'lookup']);
                Route::get('grants', [AdminController::class, 'grants']);
            });
            Route::middleware('role:owner|manager,mfa')->group(function () {
                Route::post('grants', [AdminController::class, 'createGrant']);
                Route::patch('grants/{id}', [AdminController::class, 'updateGrant']);
                Route::post('grants/{id}/revoke', [AdminController::class, 'revokeGrant']);
            });
            Route::get('roles', [AdminController::class, 'roles'])->middleware('role:owner');
            Route::get('audit', [AdminController::class, 'audit'])->middleware('role:owner');
            Route::middleware('role:owner,mfa')->group(function () {
                Route::post('roles', [AdminController::class, 'appointManager']);
                Route::post('roles/{id}/remove', [AdminController::class, 'removeRole']);
            });
        });
    });
});
