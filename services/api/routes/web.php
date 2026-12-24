<?php

use Illuminate\Support\Facades\Route;

// Essential public pages only. No product website, web diary or dashboard.
foreach (['privacy', 'terms', 'support', 'delete-account', 'urgent-help'] as $page) {
    Route::view('/'.$page, 'pages.'.$page);
}
// App-link targets for email verification and password reset. The token stays in the fragment.
Route::view('/verify-email', 'pages.open-app');
Route::view('/reset-password', 'pages.open-app');
