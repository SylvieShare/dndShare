if ('serviceWorker' in navigator) {
    navigator.serviceWorker.register('./worker.js', { updateViaCache: 'none' })
        .catch(() => console.warn('Офлайн-запуск недоступен.'))
}
