# Architecture

## The backend SPI

Open a popup on a window that belongs to the same backend instance.
A top-level child also needs an open top-level parent from that instance.
Passing `null` to `parent` detaches the child.

In a headless test, `resize` requests a size. Each `Resized` handler sees
the logical size carried by its event, including when several requests
are waiting. Use `resizeTo` to simulate a drag that changes the size
immediately and queues a notification.
