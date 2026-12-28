class BridgeError(Exception):
    """A problem worth showing to the user. `code` lets the window and the iPhone react to it."""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message
